const NATIVE_APP = "hscookies";

let port = null;
let prepareInFlight = false;
let registeredFpScript = null;

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function errorText(error) {
  return error && error.message ? error.message : String(error);
}

async function log(message) {
  try {
    if (port) {
      port.postMessage({ type: "log", message: String(message) });
      return;
    }
  } catch (e) {}
  try {
    await browser.runtime.sendNativeMessage(NATIVE_APP, { type: "log", message: String(message) });
  } catch (e) {}
}

let trackedHosts = new Set();
let lastVerifiedStoreId = "";
let lastLoggedNavKey = "";

function hostFromCookie(cookie, fallbackUrl) {
  const domain = String(cookie.domain || "").trim().replace(/^\.+/, "");
  if (domain) return domain.toLowerCase();
  const candidateUrl = cookie.url || fallbackUrl;
  if (!candidateUrl) return "";
  try {
    return new URL(candidateUrl).hostname.toLowerCase();
  } catch (e) {
    return "";
  }
}

function sameSite(value) {
  const clean = String(value || "").toLowerCase();
  if (clean === "strict") return "strict";
  if (clean === "lax") return "lax";
  if (clean === "none" || clean === "no_restriction") return "no_restriction";
  return undefined;
}

function safeContextIds(contextId) {
  const bytes = new TextEncoder().encode(String(contextId || ""));
  let hex = "";
  bytes.forEach((byte) => {
    hex += byte.toString(16).padStart(2, "0");
  });
  const trimmed = hex.replace(/^0+/, "") || "0";
  return Array.from(new Set(["gvctx" + hex, "gvctx" + trimmed]));
}

function candidateStoreIds(contextId) {
  const candidates = [];
  if (contextId) {
    for (const safeId of safeContextIds(contextId)) {
      candidates.push("firefox-container-" + safeId);
      candidates.push(safeId);
    }
    candidates.push("firefox-container-" + contextId);
    candidates.push(String(contextId));
  }
  candidates.push("firefox-default");
  candidates.push("");
  return Array.from(new Set(candidates));
}

async function findStoreIds(contextId) {
  const candidates = candidateStoreIds(contextId);
  await log("Candidate store IDs: " + candidates.map((id) => id || "(default)").join(", "));
  const found = [];
  const fallbackStores = [];

  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const tabs = await browser.tabs.query({});
      if (tabs.length > 0 || attempt === 1) {
        await log("tabs.query attempt=" + (attempt + 1) + " count=" + tabs.length + " storeIds=" + tabs.map((tab) => tab.cookieStoreId || "").join(", "));
        for (const tab of tabs) {
          if (tab.cookieStoreId && tab.cookieStoreId !== "firefox-private") {
            found.push(tab.cookieStoreId);
          }
        }
        break;
      }
    } catch (e) {
      await log("tabs.query failed: " + errorText(e));
      break;
    }
    await sleep(200);
  }

  try {
    const stores = await browser.cookies.getAllCookieStores();
    await log("getAllCookieStores returned: " + stores.map((store) => store.id + "(" + (store.tabIds || []).length + ")").join(", "));
    for (const store of stores) {
      if (!store.id || store.id === "firefox-private") continue;
      if (store.tabIds && store.tabIds.length) {
        found.push(store.id);
      } else {
        fallbackStores.push(store.id);
      }
    }
  } catch (e) {
    await log("getAllCookieStores failed: " + errorText(e));
  }

  const ordered = [];
  const pushUnique = (id) => {
    if (!ordered.includes(id)) ordered.push(id);
  };
  found.forEach(pushUnique);
  fallbackStores.forEach(pushUnique);
  candidates.forEach(pushUnique);
  await log("Final store IDs to try: " + ordered.map((id) => id || "(default)").join(", "));
  return ordered;
}

function parseExpirationSeconds(cookie) {
  const raw = cookie.expires != null ? cookie.expires : cookie.expirationDate;
  if (raw == null || raw === "" || raw === false) return { isSession: true, seconds: 0 };
  let num = Number(raw);
  if (!Number.isFinite(num) && typeof raw === "string") {
    const parsedMs = Date.parse(raw);
    if (Number.isFinite(parsedMs)) num = parsedMs / 1000;
  }
  if (!Number.isFinite(num) || num <= 0) return { isSession: true, seconds: 0 };
  if (num > 1e11) num = num / 1000;
  return { isSession: false, seconds: num };
}

function cookieDetails(cookie, fallbackUrl) {
  if (!cookie || !cookie.name) return { details: null, host: "", reason: "missing-name" };
  const host = hostFromCookie(cookie, fallbackUrl);
  if (!host) return { details: null, host: "", reason: "missing-host:" + String(cookie.name) };

  const exp = parseExpirationSeconds(cookie);
  const nowSec = Date.now() / 1000;
  if (!exp.isSession && exp.seconds < nowSec) {
    return {
      details: null,
      host,
      reason: String(cookie.name) + "@" + host + "(expired:" + Math.round(exp.seconds) + "<now:" + Math.round(nowSec) + ")",
    };
  }

  const name = String(cookie.name);
  const rawDomain = String(cookie.domain || "").trim();
  const rawPath = cookie.path ? String(cookie.path).trim() : "/";
  const path = rawPath.startsWith("/") ? rawPath : "/" + rawPath;
  const isHostPrefix = name.startsWith("__Host-");
  const isSecurePrefix = name.startsWith("__Secure-");
  const secure = isHostPrefix || isSecurePrefix ? true : !!cookie.secure;
  const scheme = cookie.secure === false && (host === "localhost" || host === "127.0.0.1") ? "http" : "https";

  const details = {
    url: scheme + "://" + host + path,
    name,
    value: cookie.value == null ? "" : String(cookie.value),
    path,
    secure,
    httpOnly: !!cookie.httpOnly,
  };
  const isDomainCookie = !isHostPrefix && (rawDomain.startsWith(".") || cookie.hostOnly === false);
  if (isDomainCookie) {
    details.domain = host;
  }
  const ss = sameSite(cookie.sameSite);
  if (ss && (ss !== "no_restriction" || secure)) {
    details.sameSite = ss;
  }
  if (!exp.isSession) {
    details.expirationDate = exp.seconds;
  }
  return { details, host, reason: "" };
}

async function setCookieWithStore(baseDetails, storeId) {
  if (!baseDetails) return { ok: false, error: "invalid cookie details" };
  const attempts = [];
  const a1 = { ...baseDetails };
  if (storeId) a1.storeId = storeId;
  attempts.push(a1);

  if (a1.sameSite) {
    const a2 = { ...a1 };
    delete a2.sameSite;
    attempts.push(a2);
  }
  if (a1.domain) {
    const a3 = { ...a1 };
    delete a3.domain;
    attempts.push(a3);
    if (a3.sameSite) {
      const a4 = { ...a3 };
      delete a4.sameSite;
      attempts.push(a4);
    }
  }

  let lastError = "";
  for (let i = 0; i < attempts.length; i++) {
    try {
      const saved = await browser.cookies.set(attempts[i]);
      if (saved && saved.name) {
        return {
          ok: true,
          attempt: i + 1,
          returnedStoreId: saved.storeId || "",
          hostOnly: !!saved.hostOnly,
        };
      }
      lastError = "cookies.set returned null";
    } catch (e) {
      lastError = errorText(e);
    }
  }
  return { ok: false, error: lastError || "cookies.set failed" };
}

async function readBackProbeCookie(item, storeId) {
  try {
    const query = { url: item.details.url, name: item.details.name };
    if (storeId) query.storeId = storeId;
    const found = await browser.cookies.getAll(query);
    if (found && found.length > 0) return found.length;
    if (storeId) {
      const alt = await browser.cookies.getAll({ name: item.details.name, domain: item.host, storeId });
      if (alt && alt.length > 0) return alt.length;
    }
  } catch (e) {}
  return 0;
}

function summarizeCookieNames(list, limit = 16) {
  return list
    .slice(0, limit)
    .map((c) => c.name + (c.httpOnly ? ":H" : "") + (c.hostOnly ? ":O" : ":D"))
    .join(", ");
}

async function verifyUrlCookies(testUrl, storeId, label) {
  try {
    const query = { url: testUrl };
    if (storeId) query.storeId = storeId;
    const matched = await browser.cookies.getAll(query);
    await log(
      "Verify " + label + " store=" + (storeId || "(default)") +
      " count=" + matched.length +
      (matched.length ? " names=[" + summarizeCookieNames(matched) + "]" : "")
    );
    return matched.length;
  } catch (e) {
    await log("Verify " + label + " failed: " + errorText(e));
    return 0;
  }
}

async function applyCookies(cookies, contextId, startUrl) {
  await log("applyCookies start total=" + (cookies || []).length + " contextId=" + (contextId || "(default)"));
  const validItems = [];
  const skippedReasons = [];
  trackedHosts = new Set();

  (cookies || []).forEach((cookie, index) => {
    const parsed = cookieDetails(cookie, startUrl);
    if (parsed.details) {
      validItems.push({ index: validItems.length, rawIndex: index, details: parsed.details, host: parsed.host });
      trackedHosts.add(parsed.host);
    } else if (parsed.reason) {
      skippedReasons.push(parsed.reason);
    }
  });

  await log("Valid cookie details count=" + validItems.length + " skipped=" + skippedReasons.length);
  if (skippedReasons.length) {
    await log("Skipped cookies: " + skippedReasons.slice(0, 12).join(", "));
  }
  if (!validItems.length) return { count: 0, verifiedCount: 0, storeId: "", error: "" };

  const storeIds = await findStoreIds(contextId);
  const priorityNames = ["c_user", "xs", "datr", "sb", "dbln"];
  const probeItems = [
    ...validItems.filter((item) => priorityNames.includes(item.details.name)),
    ...validItems.filter((item) => !priorityNames.includes(item.details.name)),
  ].slice(0, 5);

  let workingStore = null;
  let probedItem = null;
  let applied = 0;
  let lastError = "";

  for (const storeId of storeIds) {
    for (const candidate of probeItems) {
      await log("Probing storeId=" + (storeId || "(default)") + " cookie=" + candidate.details.name + "@" + candidate.host);
      const result = await setCookieWithStore(candidate.details, storeId);
      if (result.ok) {
        const readBackCount = await readBackProbeCookie(candidate, storeId);
        if (readBackCount > 0) {
          workingStore = storeId;
          probedItem = candidate;
          applied = 1;
          await log(
            "Probe verified storeId=" + (storeId || "(default)") +
            " returnedStore=" + (result.returnedStoreId || "(none)") +
            " readBack=" + readBackCount +
            " cookie=" + candidate.details.name + "@" + candidate.host +
            " attempt=" + result.attempt
          );
          break;
        }
        lastError = "getAll returned 0 after set (returnedStore=" + (result.returnedStoreId || "none") + ")";
        await log("Probe verify failed storeId=" + (storeId || "(default)") + " error=" + lastError);
      } else {
        lastError = result.error || "";
        await log("Probe failed storeId=" + (storeId || "(default)") + " error=" + lastError);
      }
    }
    if (workingStore !== null) break;
  }

  if (workingStore === null) {
    await log("No working cookie store found");
    return { count: 0, verifiedCount: 0, storeId: "", error: lastError };
  }

  lastVerifiedStoreId = workingStore;
  const rest = validItems.filter((item) => item !== probedItem);
  const failedItems = [];
  for (let i = 0; i < rest.length; i += 25) {
    const batch = rest.slice(i, i + 25);
    const results = await Promise.all(batch.map((item) => setCookieWithStore(item.details, workingStore)));
    let ok = 0;
    results.forEach((res, idx) => {
      if (res.ok) {
        ok++;
      } else {
        const item = batch[idx];
        failedItems.push(item.details.name + "@" + item.host + "(" + (res.error || "failed") + ")");
      }
    });
    const failed = results.length - ok;
    applied += ok;
    await log("Batch " + (Math.floor(i / 25) + 1) + " done ok=" + ok + " failed=" + failed + " appliedSoFar=" + applied);
  }
  if (failedItems.length) {
    await log("Failed cookies: " + failedItems.slice(0, 12).join(", "));
  }

  let verifiedCount = applied;
  let verifiedKnown = false;
  try {
    const inStore = await browser.cookies.getAll(workingStore ? { storeId: workingStore } : {});
    const allStores = await browser.cookies.getAll({});
    verifiedCount = inStore.length;
    verifiedKnown = true;
    await log(
      "Verify store totals: targetStore=" + (workingStore || "(default)") +
      " inStore=" + inStore.length +
      " allStores=" + allStores.length +
      (inStore.length ? " sample=[" + summarizeCookieNames(inStore, 12) + "]" : "")
    );
  } catch (e) {
    await log("Verify store totals failed: " + errorText(e));
  }

  if (Array.from(trackedHosts).some((h) => h.includes("facebook.com"))) {
    await verifyUrlCookies("https://www.facebook.com/", workingStore, "www.facebook.com");
  }
  if (startUrl && /^https?:\/\//i.test(startUrl)) {
    try {
      const startOrigin = new URL(startUrl).origin + "/";
      await verifyUrlCookies(startOrigin, workingStore, startOrigin);
    } catch (e) {}
  }

  const reportedCount = verifiedKnown ? Math.min(applied, verifiedCount) : applied;
  await log("applyCookies finished set=" + applied + " verifiedInStore=" + verifiedCount + " validTotal=" + validItems.length + " storeId=" + (workingStore || "(default)"));
  return { count: reportedCount, setCount: applied, verifiedCount, storeId: workingStore, error: "" };
}

function buildPageSpoofFnBody(cfgLiteral) {
  return `(function(cfg){
    try {
      if (window.__hsFpDone) return;
      window.__hsFpDone = true;

      var hashSeed = 2166136261;
      var seedStr = String(cfg.seed || cfg.userAgent || "hsbrowser");
      for (var s = 0; s < seedStr.length; s++) {
        hashSeed ^= seedStr.charCodeAt(s);
        hashSeed = Math.imul(hashSeed, 16777619);
      }
      function nextUnit() {
        hashSeed ^= hashSeed << 13;
        hashSeed ^= hashSeed >>> 17;
        hashSeed ^= hashSeed << 5;
        return ((hashSeed >>> 0) % 10000) / 10000;
      }

      function defGetter(target, prop, value) {
        if (!target) return;
        try {
          Object.defineProperty(target, prop, {
            get: function() { return value; },
            configurable: true
          });
        } catch (e) {}
      }

      var navProto = typeof Navigator !== "undefined" ? Navigator.prototype : navigator;
      if (cfg.language) {
        defGetter(navProto, "language", cfg.language);
      }
      if (Array.isArray(cfg.languages) && cfg.languages.length) {
        var langs = cfg.languages.slice();
        defGetter(navProto, "languages", langs);
      }
      if (cfg.platform) defGetter(navProto, "platform", cfg.platform);
      if (cfg.vendor) defGetter(navProto, "vendor", cfg.vendor);
      if (cfg.cpuCores > 0) defGetter(navProto, "hardwareConcurrency", cfg.cpuCores);
      if (cfg.deviceMemory > 0 && /Chrome|Edg|CriOS/i.test(cfg.userAgent || "")) {
        defGetter(navProto, "deviceMemory", cfg.deviceMemory);
      }
      if (cfg.doNotTrack === "1" || cfg.doNotTrack === "0") {
        defGetter(navProto, "doNotTrack", cfg.doNotTrack);
      } else if (cfg.doNotTrack === "null") {
        defGetter(navProto, "doNotTrack", null);
      }

      if (cfg.screenWidth > 0 && cfg.screenHeight > 0 && typeof Screen !== "undefined") {
        defGetter(Screen.prototype, "width", cfg.screenWidth);
        defGetter(Screen.prototype, "height", cfg.screenHeight);
        defGetter(Screen.prototype, "availWidth", cfg.screenWidth);
        defGetter(Screen.prototype, "availHeight", Math.max(0, cfg.screenHeight - 40));
        defGetter(Screen.prototype, "colorDepth", 24);
        defGetter(Screen.prototype, "pixelDepth", 24);
        if (cfg.pixelRatio > 0) defGetter(window, "devicePixelRatio", cfg.pixelRatio);
      }

      if (cfg.timezone && typeof Intl !== "undefined" && Intl.DateTimeFormat) {
        var tz = cfg.timezone;
        var OrigDTF = Intl.DateTimeFormat;
        var origGetOffset = Date.prototype.getTimezoneOffset;
        var origToString = Date.prototype.toString;
        var origToTimeString = Date.prototype.toTimeString;
        var origLocaleString = Date.prototype.toLocaleString;
        var origLocaleDate = Date.prototype.toLocaleDateString;
        var origLocaleTime = Date.prototype.toLocaleTimeString;

        function computeOffsetMinutes(ms) {
          try {
            var parts = new OrigDTF("en-US", {
              timeZone: tz,
              year: "numeric", month: "2-digit", day: "2-digit",
              hour: "2-digit", minute: "2-digit", second: "2-digit",
              hour12: false
            }).formatToParts(new Date(ms));
            var map = {};
            for (var i = 0; i < parts.length; i++) map[parts[i].type] = parts[i].value;
            var h = Number(map.hour === "24" ? "0" : map.hour);
            var utcWall = Date.UTC(Number(map.year), Number(map.month) - 1, Number(map.day), h, Number(map.minute), Number(map.second));
            return Math.round((ms - utcWall) / 60000);
          } catch (e) {
            return origGetOffset.call(new Date(ms));
          }
        }

        function withTz(options) {
          var copy = options ? Object.assign({}, options) : {};
          if (!copy.timeZone) copy.timeZone = tz;
          return copy;
        }

        function DateTimeFormatProxy(locales, options) {
          return new OrigDTF(locales, withTz(options));
        }
        DateTimeFormatProxy.prototype = OrigDTF.prototype;
        DateTimeFormatProxy.supportedLocalesOf = OrigDTF.supportedLocalesOf;
        Intl.DateTimeFormat = DateTimeFormatProxy;

        Date.prototype.getTimezoneOffset = function() {
          var ms = this.getTime();
          if (isNaN(ms)) return NaN;
          return computeOffsetMinutes(ms);
        };
        Date.prototype.toLocaleString = function(locales, options) {
          return origLocaleString.call(this, locales, withTz(options));
        };
        Date.prototype.toLocaleDateString = function(locales, options) {
          return origLocaleDate.call(this, locales, withTz(options));
        };
        Date.prototype.toLocaleTimeString = function(locales, options) {
          return origLocaleTime.call(this, locales, withTz(options));
        };
        Date.prototype.toTimeString = function() {
          try {
            return new OrigDTF("en-US", { timeZone: tz, hour12: false, hour: "2-digit", minute: "2-digit", second: "2-digit", timeZoneName: "long" }).format(this);
          } catch (e) {
            return origToTimeString.call(this);
          }
        };
        Date.prototype.toString = function() {
          try {
            return new OrigDTF("en-US", { timeZone: tz, weekday: "short", month: "short", day: "2-digit", year: "numeric", hour12: false, hour: "2-digit", minute: "2-digit", second: "2-digit", timeZoneName: "short" }).format(this);
          } catch (e) {
            return origToString.call(this);
          }
        };
      }

      if (cfg.geoEnabled && typeof cfg.geoLat === "number" && typeof cfg.geoLng === "number" && navigator.geolocation) {
        var makePos = function() {
          return {
            coords: {
              latitude: cfg.geoLat,
              longitude: cfg.geoLng,
              accuracy: cfg.geoAccuracy || 30,
              altitude: null,
              altitudeAccuracy: null,
              heading: null,
              speed: null
            },
            timestamp: Date.now()
          };
        };
        navigator.geolocation.getCurrentPosition = function(success) {
          if (typeof success === "function") setTimeout(function() { success(makePos()); }, 15);
        };
        navigator.geolocation.watchPosition = function(success) {
          if (typeof success === "function") setTimeout(function() { success(makePos()); }, 15);
          return 1;
        };
      }

      if (cfg.webrtcMode === "disable") {
        try {
          window.RTCPeerConnection = undefined;
          window.webkitRTCPeerConnection = undefined;
          window.mozRTCPeerConnection = undefined;
        } catch (e) {}
      }

      if (cfg.canvasNoise && typeof HTMLCanvasElement !== "undefined") {
        var shift = Math.floor(nextUnit() * 3) + 1;
        var origToDataURL = HTMLCanvasElement.prototype.toDataURL;
        var origToBlob = HTMLCanvasElement.prototype.toBlob;
        var origGetImageData = typeof CanvasRenderingContext2D !== "undefined" ? CanvasRenderingContext2D.prototype.getImageData : null;

        function noisyCopy(canvas) {
          try {
            var w = canvas.width, h = canvas.height;
            if (!w || !h || w * h > 4000000) return canvas;
            var copy = document.createElement("canvas");
            copy.width = w;
            copy.height = h;
            var ctx = copy.getContext("2d");
            if (!ctx) return canvas;
            ctx.drawImage(canvas, 0, 0);
            var img = ctx.getImageData(0, 0, Math.min(w, 8), Math.min(h, 8));
            if (img && img.data && img.data.length >= 4) {
              img.data[0] = (img.data[0] ^ shift) & 255;
              ctx.putImageData(img, 0, 0);
            }
            return copy;
          } catch (e) {
            return canvas;
          }
        }

        HTMLCanvasElement.prototype.toDataURL = function() {
          return origToDataURL.apply(noisyCopy(this), arguments);
        };
        if (origToBlob) {
          HTMLCanvasElement.prototype.toBlob = function() {
            return origToBlob.apply(noisyCopy(this), arguments);
          };
        }
        if (origGetImageData) {
          CanvasRenderingContext2D.prototype.getImageData = function() {
            var data = origGetImageData.apply(this, arguments);
            try {
              if (data && data.data && data.data.length >= 4) data.data[0] = (data.data[0] ^ shift) & 255;
            } catch (e) {}
            return data;
          };
        }
      }

      if (cfg.audioNoise) {
        var delta = (nextUnit() - 0.5) * 0.0001;
        if (typeof AudioBuffer !== "undefined" && AudioBuffer.prototype.getChannelData) {
          var noisyBuffers = typeof WeakSet !== "undefined" ? new WeakSet() : null;
          var origGetChannelData = AudioBuffer.prototype.getChannelData;
          AudioBuffer.prototype.getChannelData = function() {
            var arr = origGetChannelData.apply(this, arguments);
            try {
              if (arr && arr.length > 0 && (!noisyBuffers || !noisyBuffers.has(this))) {
                if (noisyBuffers) noisyBuffers.add(this);
                arr[0] += delta;
              }
            } catch (e) {}
            return arr;
          };
        }
        if (typeof AnalyserNode !== "undefined" && AnalyserNode.prototype.getFloatFrequencyData) {
          var origGetFloat = AnalyserNode.prototype.getFloatFrequencyData;
          AnalyserNode.prototype.getFloatFrequencyData = function(array) {
            origGetFloat.call(this, array);
            if (array && array.length) {
              for (var i = 0; i < array.length; i += 17) array[i] += 0.0001;
            }
          };
        }
      }
    } catch (err) {}
  })(${cfgLiteral});`;
}

function buildContentScriptCode(fingerprint) {
  const cfgLiteral = JSON.stringify(fingerprint || {});
  const pagePayload = buildPageSpoofFnBody(cfgLiteral);
  return `(function(){
    var cfg = ${cfgLiteral};
    try {
      var code = ${JSON.stringify(pagePayload)};
      var parent = document.head || document.documentElement;
      if (parent) {
        var s = document.createElement("script");
        s.textContent = code;
        parent.appendChild(s);
        s.remove();
      }
    } catch (e) {}
    try {
      if (typeof window.wrappedJSObject !== "undefined" && !window.wrappedJSObject.__hsFpDone && typeof exportFunction === "function" && typeof cloneInto === "function") {
        var w = window.wrappedJSObject;
        w.__hsFpDone = true;
        function defX(target, prop, val) {
          if (!target) return;
          try {
            var clonedVal = (val && typeof val === "object") ? cloneInto(val, w) : val;
            var desc = cloneInto({ get: exportFunction(function() { return clonedVal; }, w), configurable: true }, w, { cloneFunctions: true });
            w.Object.defineProperty(target, prop, desc);
          } catch (err) {}
        }
        var navProto = w.Navigator ? w.Navigator.prototype : w.navigator;
        if (cfg.language) defX(navProto, "language", cfg.language);
        if (Array.isArray(cfg.languages) && cfg.languages.length) defX(navProto, "languages", cfg.languages);
        if (cfg.platform) defX(navProto, "platform", cfg.platform);
        if (cfg.vendor) defX(navProto, "vendor", cfg.vendor);
        if (cfg.cpuCores > 0) defX(navProto, "hardwareConcurrency", cfg.cpuCores);
        if (cfg.deviceMemory > 0 && /Chrome|Edg|CriOS/i.test(cfg.userAgent || "")) defX(navProto, "deviceMemory", cfg.deviceMemory);
        if (cfg.doNotTrack === "1" || cfg.doNotTrack === "0") defX(navProto, "doNotTrack", cfg.doNotTrack);
        else if (cfg.doNotTrack === "null") defX(navProto, "doNotTrack", null);
        if (cfg.webrtcMode === "disable") {
          try { w.RTCPeerConnection = undefined; w.webkitRTCPeerConnection = undefined; w.mozRTCPeerConnection = undefined; } catch (err) {}
        }
        if (cfg.geoEnabled && typeof cfg.geoLat === "number" && typeof cfg.geoLng === "number" && w.navigator && w.navigator.geolocation) {
          var makePos = function() {
            return cloneInto({
              coords: { latitude: cfg.geoLat, longitude: cfg.geoLng, accuracy: cfg.geoAccuracy || 30, altitude: null, altitudeAccuracy: null, heading: null, speed: null },
              timestamp: Date.now()
            }, w);
          };
          w.navigator.geolocation.getCurrentPosition = exportFunction(function(ok) { if (typeof ok === "function") setTimeout(function() { ok(makePos()); }, 15); }, w);
          w.navigator.geolocation.watchPosition = exportFunction(function(ok) { if (typeof ok === "function") setTimeout(function() { ok(makePos()); }, 15); return 1; }, w);
        }
      }
    } catch (e) {}
  })();`;
}

async function registerFingerprintScript(fingerprint) {
  if (!browser.contentScripts || !browser.contentScripts.register) {
    await log("browser.contentScripts.register unavailable");
    return false;
  }
  if (registeredFpScript && typeof registeredFpScript.unregister === "function") {
    try {
      await registeredFpScript.unregister();
    } catch (e) {}
    registeredFpScript = null;
  }
  const code = buildContentScriptCode(fingerprint);
  registeredFpScript = await browser.contentScripts.register({
    matches: ["<all_urls>"],
    js: [{ code }],
    runAt: "document_start",
    allFrames: true,
    matchAboutBlank: false,
  });
  await log("Fingerprint document_start script registered");
  return true;
}

function parseCookies(message) {
  if (!message) return [];
  if (Array.isArray(message.cookies)) return message.cookies;
  if (typeof message.cookiesJson === "string") {
    try {
      const parsed = JSON.parse(message.cookiesJson);
      return Array.isArray(parsed) ? parsed : [];
    } catch (e) {
      return [];
    }
  }
  return [];
}

let sessionReceived = false;

async function replyHost(payload) {
  try {
    if (port) {
      port.postMessage(payload);
      return;
    }
  } catch (e) {}
  try {
    await browser.runtime.sendNativeMessage(NATIVE_APP, payload);
  } catch (e) {}
}

async function handleGetCookies(message) {
  try {
    const storeId = (message && message.storeId) || lastVerifiedStoreId || "firefox-default";
    let list = await browser.cookies.getAll({ storeId });
    if (!list || !list.length) {
      list = await browser.cookies.getAll({});
    }
    const mapped = (list || []).slice(0, 400).map((c) => ({
      name: String(c.name || ""),
      domain: String(c.domain || ""),
      path: String(c.path || "/"),
      value: c.value == null ? "" : String(c.value),
      httpOnly: !!c.httpOnly,
      secure: !!c.secure,
      sameSite: String(c.sameSite || ""),
      hostOnly: !!c.hostOnly,
      session: !!c.session,
      expirationDate: Number(c.expirationDate || 0),
    }));
    await replyHost({
      type: "cookiesList",
      storeId,
      total: (list || []).length,
      cookiesJson: JSON.stringify(mapped),
    });
  } catch (e) {
    await log("getCookies failed: " + errorText(e));
    await replyHost({
      type: "cookiesList",
      storeId: lastVerifiedStoreId || "firefox-default",
      total: 0,
      cookiesJson: "[]",
      error: errorText(e),
    });
  }
}

async function handleMessage(message) {
  if (!message) return;
  if (message.type === "getCookies") {
    await handleGetCookies(message);
    return;
  }
  if (message.type === "updateFingerprint") {
    let fpRegistered = false;
    try {
      if (message.fingerprint) {
        fpRegistered = await registerFingerprintScript(message.fingerprint);
      }
    } catch (fpErr) {
      await log("updateFingerprint failed: " + errorText(fpErr));
    }
    await replyHost({ type: "fingerprintUpdated", fpRegistered });
    return;
  }
  if (message.type !== "prepareSession" && message.type !== "applyCookies") return;
  if (prepareInFlight) {
    await log("prepareSession ignored: already running");
    return;
  }
  sessionReceived = true;
  prepareInFlight = true;
  try {
    let fpRegistered = false;
    if (message.fingerprint) {
      try {
        fpRegistered = await registerFingerprintScript(message.fingerprint);
      } catch (fpErr) {
        await log("Fingerprint registration failed: " + errorText(fpErr));
      }
    }

    const cookies = parseCookies(message);
    await log("prepareSession cookies=" + cookies.length + " contextId=" + (message.contextId || "(default)") + " fpRegistered=" + fpRegistered);
    let result = { count: 0, verifiedCount: 0, storeId: "", error: "" };
    if (cookies.length > 0) {
      result = await applyCookies(cookies, message.contextId || "", message.startUrl || "");
    }
    const payload = {
      type: message.type === "prepareSession" ? "sessionReady" : "cookiesDone",
      count: result.count,
      verifiedCount: result.verifiedCount || 0,
      total: cookies.length,
      storeId: result.storeId || "firefox-default",
      fpRegistered,
      error: result.error,
    };
    await log("Sending " + payload.type + " count=" + payload.count + "/" + payload.total + " verified=" + payload.verifiedCount + " fp=" + fpRegistered);
    await replyHost(payload);
  } catch (e) {
    await log("prepareSession failed: " + errorText(e));
    await replyHost({
      type: message.type === "prepareSession" ? "sessionReady" : "cookiesDone",
      count: 0,
      total: 0,
      storeId: "",
      fpRegistered: false,
      error: errorText(e),
    });
  } finally {
    prepareInFlight = false;
  }
}

async function pollNativeSession() {
  if (sessionReceived || prepareInFlight) return;
  try {
    await log("Trying sendNativeMessage getSession fallback");
    const reply = await browser.runtime.sendNativeMessage(NATIVE_APP, { type: "getSession" });
    if (reply && (reply.type === "prepareSession" || reply.type === "applyCookies")) {
      await handleMessage(reply);
      return;
    }
  } catch (e) {
    console.warn("hscookies getSession failed:", errorText(e));
  }
  if (!sessionReceived) {
    setTimeout(pollNativeSession, 1200);
  }
}

function connect() {
  try {
    port = browser.runtime.connectNative(NATIVE_APP);
    port.onMessage.addListener(handleMessage);
    port.onDisconnect.addListener(() => {
      port = null;
      prepareInFlight = false;
      setTimeout(connect, 800);
    });
    port.postMessage({ type: "ready" });
  } catch (e) {
    console.warn("hscookies connectNative failed:", errorText(e));
    port = null;
    setTimeout(connect, 800);
  }
}

if (browser.tabs && browser.tabs.onUpdated) {
  browser.tabs.onUpdated.addListener(async (_tabId, changeInfo, tab) => {
    try {
      if (changeInfo.status !== "complete" && !changeInfo.url) return;
      const rawUrl = (tab && tab.url) || changeInfo.url || "";
      if (!/^https?:\/\//i.test(rawUrl)) return;
      const parsed = new URL(rawUrl);
      const host = parsed.hostname.toLowerCase();
      const matchesTracked = Array.from(trackedHosts).some(
        (h) => host === h || host.endsWith("." + h) || h.endsWith("." + host)
      );
      if (!matchesTracked) return;
      const navKey = parsed.origin + "|" + (tab.cookieStoreId || "") + "|" + (changeInfo.status || "");
      if (navKey === lastLoggedNavKey) return;
      lastLoggedNavKey = navKey;
      const storeToQuery = (tab && tab.cookieStoreId) || lastVerifiedStoreId || undefined;
      const found = await browser.cookies.getAll({
        url: parsed.origin + parsed.pathname,
        ...(storeToQuery ? { storeId: storeToQuery } : {}),
      });
      await log(
        "Nav cookie check origin=" + parsed.origin +
        " tabStore=" + ((tab && tab.cookieStoreId) || "(none)") +
        " matched=" + found.length +
        (found.length ? " names=[" + summarizeCookieNames(found) + "]" : "")
      );
    } catch (e) {}
  });
}

connect();
setTimeout(pollNativeSession, 1200);
