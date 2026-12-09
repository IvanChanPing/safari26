# Changelog — Safari26 (iOS 26 Safari look for Android)

## 0.2 — 2026-12-09
- Engine: Mozilla GeckoView 162 (Firefox engine) with strict privacy defaults — strict tracking protection, cookies
  isolated per site, cookie purging, tracking-parameter stripping, Global Privacy Control.
- Real browsing on the Start Page base: floating bottom bar (Back / Back+Forward capsule, address capsule with page
  menu button, reload/stop and progress line, ••• button). Swipe sideways on the address bar to switch tabs, swipe up
  for all tabs.
- Search screen: field above the keyboard, Google Suggestions, "On This Page" matches. Find on Page bar.
- Page menu (Find, smaller/larger text, •••, Show/Hide Reader) and the full Page Menu: Privacy Report, Hide Toolbar,
  Request Desktop Website, Print, Report a Website Issue, Connection Security Details, Add to Favorites, Add Bookmark,
  Add to Reading List, Move to Tab Group, Pin Tab, and Website Settings (desktop, reader, camera, microphone, location).
- Reader view with white / sepia / gray / black themes and font choice.
- Long-press a link: live preview + Open, Open in New Tab, Open in Tab Group (incl. new group), Download, Reading List,
  Copy, Share.
- Tabs: tab overview with group switcher, tab groups (create, rename, delete, arrange, copy links, bookmark all),
  Private Browsing with optional fingerprint/screen-lock lock.
- Bookmarks, Reading List and History; Add/Edit Bookmark with folders; Start Page Favorites, Privacy Report count and
  Recently Closed Tabs; Customize Start Page.
- Builds on GitHub; one APK per phone type (arm64 for phones), signed with the same key as 0.1.
- Not built: Apple-only Highlights, Hide Distracting Items, Page Menu "Edit".

## 0.1 — 2026-12-07
- New project. Base screen = iOS 26.5 Safari start page (onboarding "Start Page" card, Privacy Report card, Edit pill,
  floating Back / "Search or enter website" / More bar), built from the simulator capture in
  coord/safari-sim-20261207/SPEC/START_PAGE.md. Close (x) hides the onboarding card.
