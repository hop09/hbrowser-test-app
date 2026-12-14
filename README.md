# HS Browser Android

Android companion for HS Browser.

- Uses the same desktop account API: `https://hbrowser.app/api/auth`
- Loads profiles from `https://hbrowser.app/api/profiles`
- Creates, edits, shares, and deletes profile metadata through the same profile API
- Launches profiles on the phone with GeckoView
- Basic mobile fingerprint controls: user agent, language, timezone override, geolocation permission/fake coordinates, WebRTC mode, canvas noise, and audio noise

Desktop Chrome profile data is not copied into GeckoView. The Android app uses the synced profile settings and keeps separate GeckoView storage per profile.
