# Changelog — Safari26 (iOS 26 Safari look for Android)

- Updates: the downloaded update file is deleted automatically the next time Safari26 opens after installing it, so it no longer stays in the app's storage.
- Searches now ask for results in your phone's language and country, so with Tor on they no longer switch to the language of wherever the Tor exit happens to be (for example Estonian). Works for Google, Bing, DuckDuckGo and Yahoo, in whatever language the phone is set to. Ecosia has no way to ask for this from the search address, so it still follows the Tor exit.
- Show Reader and Hide Reader are twice as fast: Show now takes about 0.65 s instead of 1.3 s, and Hide about 0.45 s instead of 0.9 s, with the same motion.

- Address bar search in the Bottom layout: tapping the address bar now morphs the panel's address field into the search field (it widens and rides up with the keyboard while the panel fades), and Cancel morphs it back. Before, the panel just disappeared and a full-size field appeared.

- Address bar search is faster and feels like a real iPhone: timing and motion now come from a real iPhone screen recording (60 fps, no dropped frames) instead of the slowed simulator. Opening starts fast and glides into place (0.39 s), and closing is quicker (0.35 s instead of 0.41 s).
- Address bar search: opening and closing now take the same time as iOS 26 (about 0.35 s and 0.4 s, measured from a slow-motion iOS recording), and on close the field narrows straight into the address pill instead of first shrinking to a small pill and widening again.

- Bookmarks sheet: closing it no longer fades the sheet; it slides down while only the grey dim behind it fades.

- News on the Start Page: stories at the bottom of the Start Page, from the same service Firefox uses for its New Tab stories (Mozilla). Follow or block a topic from its ••• menu; long-press a story for Not Interested. Safari26 learns which topics you read on the phone (nothing is sent) and puts those first. Turn it off in Edit (Customize Start Page) > News, where blocked topics can be unblocked too. With Tor on, stories and their pictures load through Tor. Never shown in private tabs.

- Updates: every time you open Safari26 it checks GitHub for a newer build. If there is one, a pop-up shows what's new and an Update button that downloads it and opens Android's installer (Android asks once to allow Safari26 to install apps). Turn it off in Settings > General > Check for Updates.

- Show/Hide Reader now look like iOS: the page menu flies onto the address bar and turns into it (domain and Reader icon fade in), using iOS's own speed curves measured frame by frame. Show keeps the page dimmed until the Reader page wipes over it. Hide uncovers the page straight away from a picture taken at Show Reader, so there is no pause while it reloads.

- Show/Hide Reader timing re-measured from iOS frame by frame: Hide is slower and smoother (menu 0.77 s, page reveal 0.44 s, starting 0.27 s in), Show's menu takes 0.79 s and its wipe 0.5 s.

- Show Reader fixes: the page no longer turns white during the wipe (the Reader page shows through as it should), the menu keeps saying "Show Reader" while it shrinks away, and its blur fades out softly instead of ending in a hard rectangle.

- Show Reader / Hide Reader now animate like iOS 26 Safari: the page menu shrinks and blurs down into the address bar, then the Reader page wipes in from the top (Hide: the normal page is uncovered from the bottom up). Unlike iOS, you never see an empty white page: the old page stays on screen until the new one has drawn.

- Gemini: new Settings > Siri > "Use with Gemini" switch. On Android 16 and later, assistants that support Android's app actions can open a website or search the web in Safari26. (Gemini itself only uses other apps' actions for apps in Google's preview so far.)

- Settings > Siri > Show in App and Settings > Search > Show Content in Search now work: your most-visited sites are offered as app shortcuts (long-press the app icon, launcher search).

- Search Tabs: tapping anywhere outside the search field now closes search, and the blurred tabs behind it can no longer be opened by accident. Once you type, the matching tabs can be tapped as before.

- Extensions: add-ons can now open new tabs, switch to or close tabs, open their settings page, and show a different button badge or title for each tab (like Firefox).

- Fingerprint protection, Strongest: the timezone and timer precision now change on every visit too, instead of always reporting UTC and one fixed timer.

- Search bar shadow now matches iOS 26 Safari: soft black shadow taken from Safari's own shadow images (address pill: 14 % black, about 7 pt blur, 5 pt down; Bottom-layout panel: 30 % black, about 10 pt blur, 2 pt down), drawn only outside the bar so it never shows through the glass.

- The tab that reopens when you start the app now reloads once the fingerprint protection is ready, so that first page also gets the per-visit changes.

- Fix: in build 215, pages that set a text colour from script could stop working (the system-colour protection blocked it); fixed, and system colours now change per visit.

- Fingerprint protection: system colours now really change per visit (the previous build missed them), and two more display features pages can query (contrast, inverted colours) vary per visit.

- Fingerprint protection, every visit now also changes: timezone, language (also in what the browser sends to sites), the Firefox version in the browser name, the timer precision, which speech voices are listed, whether notification and storage permissions read as blocked, and system colours. Fixes from the previous test build: maths functions no longer break pages, the font list is a random part of your fonts instead of every font, storage space now always changes. Still the same for every Firefox on Android (not specific to your phone): no battery and no WebGPU information, and with Strongest on WebRTC is off.

- Fingerprint protection: element and emoji sizes, the font list, math results, screen size, some display features pages can query (colour range, HDR, reduced transparency), which video formats are "probably" playable, storage space and the processor count now get small random changes on every page load, for both noise engines. Pages keep the same values while open. Not yet changed per visit: timezone, language, browser name, system colours, speech voices, and anything read inside page workers.

- Fingerprint protection: canvas and WebGL readings now change on every page load instead of staying the same per site for the whole session, and the Firefox noise engine now also adds small changes to audio readings (it used to give every phone the same audio values).

- Tapping a link to a site whose app you have installed (X, YouTube, Instagram, ...) now opens that app straight away; links that only an app can open (phone numbers, email, "open in app" buttons) open their app too. Typed addresses, links within the same site and Private tabs stay in the browser. Android 11 and newer.

- Buttons a website pins to the bottom of the screen (cookie banners, "Accept" bars, chat buttons) now sit just above the address bar instead of hiding under it, like iOS 26 Safari; when the bar shrinks while scrolling they move down with it.

- The glass bars are a little more see-through, matching iPhone measurements over both dark and light pages (they looked too milky over dark pages).

- Bar colours matched to a real iPhone: the address field inside the bottom panel now lets the page show through (a slightly darker see-through pill instead of a grey one), bar text and icons use iOS's near-black instead of pure black, and greyed-out Back/Forward are the same faint tint iOS uses.

- Bottom layout: the address field inside the big bottom panel is now a slightly darker grey pill with no outline, like iOS, instead of an outlined capsule the same colour as the panel.

- The website name in the address bar is centred between the page-menu and reload icons, and long names end in … instead of being cut off mid-word. The Back/Forward capsule's shadow no longer shows a square edge under it.

- Pull down at the top of a page to reload it: a grey spinner appears above the page, and the page stays pulled down with the spinner turning until it has reloaded. Pages with their own touch handling (maps, games) and a scroll that just flew to the top don't trigger it.

- The glass behind the address bar and toolbar now updates while you scroll, fling or zoom, instead of staying frozen until the page reloads.

- Typing in the address bar now fills in sites you visit often (the rest of the address appears highlighted; keep typing to replace it, delete to remove it, Go to open it), with a Top Hit row first in the suggestions. Ranked by how often and how recently you visited, like Firefox.

- The address bar, toolbar and their buttons are now real glass: the web page behind them shows through blurred, with a slight lens bend at the edges on Android 13 and newer (the old plain white look stays when no page picture is ready).

- Adds real browsing on GeckoView 162 with strict privacy, plus Safari-style bar, search, page menus, reader view, link previews, tab groups, private browsing, bookmarks, reading list and history, built as per-ABI APKs signed with the 0.1 key.

- Restores each tab's history and scroll position after a restart; adds foreground-service downloads, Firefox's reader view, website prompts with saved passwords, and a real Privacy Report.

- Failed page loads now show Firefox's own error pages with Try Again, and the browser adds a slow-script Wait/Stop prompt, display-cutout fit, landscape full-screen video, visited-link colours, and ask-first prompts for storage, cookie access, protected media and VR.

- Long-press a picture to Copy or Share the image itself, and search suggestions now go through the browser engine and are never fetched in Private Browsing.

## 0.9 — 2026-12-09
- Back on a tab that was opened from another tab (a link that opens a new tab, or Open in New Tab) now closes it once its history runs out and takes you back to the tab it came from, like Safari. Works with the Back gesture and the on-screen Back button.
- Every release now has two packages: safari26.apk (normal, sends no logs) and safari26-test.apk (test build, sends logs).
- The Strongest Protection and Locked Private Browsing questions now scroll their text, so both buttons stay on screen on small phones.
- Strongest Protection now also adds Tor Browser's settings: no WebGL2, no shared-memory timers, no video calls, camera or microphone on websites, Mozilla's per-site fixes off, and one emoji font for every Android phone. Applied right away (shared memory at the next start).
- Top tab layout: after scrolling back to the top of a page, the page again starts below the address bar instead of staying under the status bar (pulling down at the top always brings the space back).
- The Strongest Protection question now also appears once for people who already had Strongest on (older builds turned it on by default), with Keep Protection On or Turn Off.
- Hide IP Address > Through Tor now turns on and off right away instead of asking you to reopen Safari26.
- The fingerprinting texts in Settings now describe only what Safari26 actually does.
- Extra Hardening (LibreWolf) now turns on and off right away instead of asking you to reopen Safari26.
- Top tab layout: the top of a page no longer gets stuck under the status bar and address bar. Pages too short to scroll keep their content below the bar, scrolling back to the top brings the space back, and pulling down at the top opens it fully.
- A tab opened from a link now appears right next to the tab you opened it from. Settings > Tabs > Open Links now starts on In Background, and it also covers links that open a new tab by themselves: you stay on your page and a short note says the tab opened.
- Strongest Protection now follows the Noise Engine. With Firefox it works like Tor Browser (canvas reads get random data). With Safari it turns on every other protection but keeps Safari's small per-site picture changes, so photo tools keep working. The AdGuard Fingerprint Blocker switch now adds to the browser's protection instead of replacing it.
- The Quad9 warning page (encrypted DNS lookup failed) now looks like iOS Safari's warning page: red lock, bold title, short text, Show Details and Try Again links, and the way past it ("visit this website") inside the details. Try Again no longer sits under the bottom toolbar. Private Browsing gets a dark version.
- The first-start Strongest Protection sheet now tells you exactly where to change it later (Settings > Advanced > Advanced Tracking and Fingerprinting Protection > Strongest Protection), and its buttons read Enable Protection and Not Now.
- Pictures drawn by websites (canvas and WebGL) now get small per-site changes from the browser engine in everyday protection, for both Safari and Firefox styles. Photo editing and QR codes keep working; the Safari-style picture add-on, which caused errors on some pages, is no longer used.
- Safari-style audio protection now also covers frames a page creates and reads straight away, which could get the real audio reading before.
- Turning Strongest Protection on or off now applies right away, including for video calls, with no restart.
- The Quad9 switch now applies right away instead of asking you to reopen the app.
- Strongest Protection is now off by default. Safari26 asks once, in an iOS-style sheet at first start, whether you want to turn it on.
- AdGuard's fingerprint blocker is now its own switch under Advanced Tracking and Fingerprinting Protection instead of a Noise Engine choice. If you had picked AdGuard, the switch is turned on for you.
- The privacy explanation no longer says Strongest makes everyone look the same.
- Quad9 encrypted DNS no longer quietly falls back to ordinary DNS. If a lookup fails you get a warning page with Try Again, or Continue Anyway for that website until you restart the app.
- Tracker blocking now really applies to tabs and link previews, including the strict social-tracker list.
- Link previews keep the cookies and website data of the profile you opened them from.
- Extra Hardening now also stops early connections to the top search suggestion.
- User-script downloads now use the browser's own network settings, including Tor.
- Noise Engine readiness now ignores outdated or incompatible replies.
- Block Ads now shows whether uBlock Origin is actually installed and turned on.
- The privacy descriptions now say what the browser does today and which Safari-style protections are still coming.
- Safari audio noise no longer breaks websites' sound tests: they showed "Permission denied to access property length" (iphey did) because the noise code passed its own private copy of the call's arguments to the page. Sound readings now get Safari's small random changes instead of an error.
- Website permission prompts now have Allow This Time: the website gets it for this visit only, nothing is saved, and it asks again once that tab goes to another website, closes, or the browser restarts.
- Search Tabs: fixed the flash at the very end of closing search, where the magnifier could vanish for a frame and the closing X's glass looked doubled under it.
- Screen refresh: the browser no longer forces 120 Hz all the time. It asks for 90 Hz while a page or the browser itself is moving and lets the phone drop lower when nothing moves.
- The browser engine's own start-up code (runtime, page session, engine thread) is now on the list Android compiles ahead of time, and the Tor library keeps exactly the parts its native code uses instead of everything.
- Every new build is now opened on a virtual Android phone on GitHub before it is published; if the app crashes, is missing code, or can't load a page, no release is made.
- New Noise Engine choice in Settings > Advanced: AdGuard. It runs AdGuard's open-source FingerprintingBlocker on every page and frame, with notifications off and a key per website renewed every day; Safari and Firefox canvas noise turn off while it is chosen.
- When a website asks to use your camera, microphone, location, protected media or similar, your answer is now remembered for that website and shows up in Website Settings, so it isn't asked again. In Private Browsing the answer is only kept until the app closes.
- Phone builds are now optimised release builds instead of debug builds: the app's code is optimised and precompiled ahead of time, built the same way as Firefox for Android. Signed with the same key, so it installs over the current app.
- Search Tabs: the magnifier flies straight into the field again instead of jumping sideways and turning grey early; the smoother ease-in/ease-out stays.
- Tab button on the Start Page: the Start Page now shrinks into its card like a web page does (it is pictured first), and its card shows the real Start Page.
- Search Tabs: the magnifier now reaches its full field size early and then glides the rest of the way into place, instead of growing and moving in lockstep.
- Link previews: tapping the big preview now grows the card itself into the page on a smooth ease-in/ease-out curve, with no grey press flash and no glimpse of the old page; the picture stays until the new page has drawn, and steps aside when the link only starts a download. Search Tabs' magnifier grows into the field on the same smooth curve.
- Start Page: Recently Closed Tabs now lists three tabs like iPhone Safari; with more than three a blue "Show All ›" opens the full list right there and "Show Less" folds it back.
- Top layout: the space under the address bar no longer gets stuck half-open after a quick scroll — it settles fully open or fully closed like Firefox's toolbar, and pulling down only reopens it once the page is really back at the top.
- Menus: press a menu row and slide your finger — the grey highlight follows your finger from row to row and lifting it picks the row you're on, like iPhone menus.
- Tab search: the magnifier now flies straight to where the search field rests above the keyboard and stops there, instead of dipping low and rising back up with the keyboard.
- First page: a one-time tip above the ••• button now says Bookmarks, Share and your open tabs live in that menu, like iPhone Safari (✕ or opening the menu hides it for good).
- First search: the one-time note about search suggestions now looks like iPhone Safari's (grey round icons, centred text, a Learn more… link to Safari & Privacy and a blue Continue button) and says where this app's suggestions come from.
- Tab search: the round magnifier now turns into the search field itself (the words and mic are uncovered as it widens, nothing fades) and the X splits off from it as its own glass circle. Link preview: tapping it grows the whole card, header and edges included, out to the screen edges, and the card no longer goes darker under the menu's dim while it grows.
- Extensions: add-ons with a toolbar button now show up in the Page Menu with their icon and badge. Tapping one opens its popup in a sheet and Settings > Extensions has Extension Settings for add-ons that have an options page.
- Smoother: the Search Tabs bubble now carries the bar look while it travels so it lands as the bar without a second pill appearing. The link preview card stays until its picture is ready and grows all the way to the bottom of the screen.
- Settings: opening a page now slides it in with its own title like iPhone Settings. The back arrow stays put while the old title leaves with its page and the sliding page has rounded corners and a soft edge shadow until it lands.
- Tab overview: tapping the round magnifier now grows it into the Search Tabs bar as it travels down to sit above the keyboard. Closing the bar sends it back up into the circle.
- Link preview: tapping the big preview now grows the card into the full page instead of closing it. The picture of the preview stays until the page itself has drawn and then fades away.
- Tab overview: the Search Tabs bar and its X are now glass like the round buttons (the cards show through blurred with a bright edge) and the cards fade into the blur instead of blurring all at once.
- Link preview: the page inside the card is now drawn as part of the screen instead of on a separate layer behind it. This targets the card that stayed blank white after the page had loaded.
- Settings > Downloads has Other… like Safari: pick any folder on the phone or a cloud drive and new downloads are saved there. The picked folder gets its own row with the check and tapping On My Phone switches back to Downloads. If the folder is moved or deleted the file goes to Downloads instead.
- Settings for Websites has more rows in Safari's style: Auto-Play (Allow All / Stop Media with Sound / Never like Safari for Mac) and Ask / Deny / Allow for Protected Media Playback / Virtual Reality / Device Storage / Cookies and Website Data / Local Network / Apps on This Phone. Local network requests now ask instead of being refused.
- The menu you get by holding a link now opens on the side of the screen where you pressed like Safari (a link on the right gets the menu on the right).
- Link menu: Open in Tab Group now opens the same stacked submenu as the tab page. The row grows into the header of a second glass panel and the rest of the menu stays behind it greyed out.
- With 3-button navigation the page now ends above Android's back / home / recents buttons so boxes a site pins to the bottom (like Google's Ask a follow-up) are no longer covered. Gesture navigation keeps the full-height page like Chrome.
- Link menu: Open in Tab Group lists only New Tab Group and your tab groups like Safari (no extra row for your normal tabs). The preview card keeps its size when that list opens.
- Tab overview: the + and ✓ buttons sit 38 points in from the edges like Safari. Search Tabs blurs the cards behind the empty field as lightly as Safari and fades them so their shape still shows.
- Tab overview: the Private / Tabs pill is only as wide as its names and sits in the middle like Safari instead of stretching across the bar.
- Settings > General > Accessibility: Use Phone Text Size (text on websites follows the phone) and a Text Size slider with a preview. The page menu A buttons change the same size.
- Settings: going Back now slides the page you are leaving off to the right on top of the page underneath. Before it slid the main page in over it.
- Settings pages remember how far you scrolled: going Back puts you where you were instead of at the top.
- Extra Hardening (LibreWolf) now also turns on more of LibreWolf's settings: no early connections or TLS early data / stricter certificates / real letters for lookalike web addresses / no PDF scripts or WebGPU.
- Search Tabs now has Safari's microphone in the empty field: what you say fills the search instead of opening a page. The field and its close button are Safari's size.
- The menu you get by holding a link is now the same width as Safari's.
- In landscape the bar is now one row at the top like Safari: back and bookmarks on the left / the address in a centred pill / share and new tab and tabs on the right. It hides while you scroll down.
- The Bottom and Top tab layouts also show your search words and a microphone on search results pages.
- Holding the address bar on a search results page now offers Copy Search Terms and Copy Link.
- On a search results page the address bar now shows your search words with a magnifier instead of the website name like Safari does and tapping the bar opens it with those words selected.
- On search results pages the reload button becomes a microphone for Voice Search like Safari.
- Quick Website Search now shows as the first row above the search suggestions.
- Tab overview glass now blurs the cards behind it like Safari: the Private and Tabs switch and the round buttons no longer show sharp text through them.
- Advanced Tracking and Fingerprinting Protection is now set to All Browsing by default with the Safari noise engine and Strongest Protection on. Settings you already changed are kept.
- Quick Website Search now learns sites the way Safari does: visiting a site that offers its own search (like Wikipedia) adds it so typing "wiki einstein" searches Wikipedia. A search you start on a site is also learned even when the site jumps straight to a result.
- Tab overview looks closer to Safari: the background has the same blue to aqua colours and the cards scroll under the round buttons instead of being cut off. The round buttons and the Private and Tabs switch are see-through glass now and the search button has a bigger magnifier.
- Strongest Protection is now on by default. If you turned it off before your choice is kept.
- Fingerprinting settings now come from one policy so Safari and Firefox noise never run on the same thing at once. The Noise Engine page shows whether the Safari preview is ready.
- New User Scripts page laid out like AdGuard. Add scripts by web address or file and switch each one on or off. Tapping a .user.js link asks to add it. Violentmonkey is no longer needed.
- New Noise Engine switch on the fingerprinting page. Pick Safari's noise or Firefox's noise to compare them.
- Canvas fingerprinting protection now uses Safari's exact formula instead of Firefox's own. Audio output latency is also reported the Safari way.
- Fingerprinting protection now adds Safari's small random changes to web audio readings. Websites also see only your main language as in Safari.
- Fingerprinting protection now hides the phone's graphics chip name from websites like Safari does.
- New Settings > User Scripts page. Turn user scripts on or off and open the script manager. Find new scripts on Greasy Fork.
- The LibreWolf settings are now an opt-in switch called Extra Hardening (LibreWolf). It turns off link prefetching and shortens the referrer sent to other sites.
- Force Enable Zoom moved to Settings > Page Zoom.
- Hide IP Address > Through Tor now uses Tor built into the app. The Orbot app is no longer needed.
- Long-pressing the address bar now lifts and enlarges the bar like iOS while the menu is open.
- Compact layout: the lifted address bar stays bright above the dimmed page while that menu is open. The side buttons fade back as in iOS.
- Reader view: the address bar plus Share and Copy now use the article's address instead of an internal reader link.
- Reader view: Reader pages are always recognised. Show Reader is available again after you leave Reader.
- Search suggestions now come from the search engine you picked instead of always Google.
- The address-bar long-press menu sits below the bar in the Top layout and above it in Compact and Bottom like Safari.
- Long-press the address bar for Share / Copy / Voice Search / Switch Tab Groups / Move to Tab Group / Close Tab like Safari.
- Hide IP Address > Through Tor (Orbot): browse through the Tor network with the free Orbot app so no website sees your IP address.
- Block Dangerous Sites (Quad9): encrypted DNS that blocks malware and phishing sites without Google. Use it with or instead of Fraudulent Website Warning.
- User Scripts (Settings) turns on Violentmonkey so you can run Greasemonkey and Tampermonkey user scripts.
- Stronger privacy after testing against fingerprinting sites. Video-call code can no longer see your local IP address. Your font list is hidden. Links no longer prefetch. The page you came from is trimmed when you visit another site.
- New Strongest Protection (Settings > Advanced > Advanced Tracking and Fingerprinting Protection) makes you look like every other user. Video calls then only use relay servers so your IP address is never shown.
- Opening Google AMP links as the original page can now be turned off.
- Advanced Tracking and Fingerprinting Protection now covers what Safari 26 protects: screen and window size plus processor core count plus the voice list plus web audio plus canvas and WebGL drawing.
- Preload Top Hit: while you type, the browser starts connecting to the best history or bookmark match so it opens faster (not in Private Browsing).
- Automatically Save Offline: pages you add to the Reading List are kept on the phone, and open from there when you have no connection.
- Settings > Advanced now explains that Ad Measurement and Apple Pay are Apple services this browser doesn’t have, so nothing is shared either way.
- Landscape Tab Bar: turn the phone sideways to see a row of your tabs above the page; tap one to switch or + for a new tab.
- Allow Website Tinting now works: the strip above the page takes the colour of the website’s top bar or background.
- Profiles: keep Work, School or other browsing apart, each with its own tabs, history, cookies and website data; switch from the tab overview.
- Your phone’s AutoFill service (Google or another password manager) can fill passwords and forms on websites (Settings > AutoFill).
- Downloaded files keep the right file type, so a saved picture opens as a picture instead of an unnamed file.
- Links to Google AMP copies of pages now open the real page, like Brave (on with Prevent Cross-Site Tracking).
- First-run tip in the tab overview, as Safari shows it: "Quickly Access All Tabs" (swipe up from the address bar); close it with its x.
- The README now lists every privacy feature in the app.
- New Block Ads switch (Settings > Privacy & Security) like Brave Shields: turns on the uBlock Origin ad blocker (you confirm the install once). Also removes TikTok, X, Instagram and Google app tracking codes from links.
- Settings > Start Page Favorites now lets you pick which bookmark folder fills the Favorites section of the Start Page.
- Quick Website Search like Safari: after you search inside a website once, type e.g. "wiki einstein" to search that site directly; Settings > Quick Website Search lists the sites and lets you remove them.
- New Siri, Search and "About Safari & Privacy" pages in Settings. Siri suggestions put your most visited sites on the app icon's long-press menu.
- Anti-fingerprinting: Safari 26-style protection is now always on (sites see less about your device), with the full noise in Private Browsing or everywhere via Advanced Tracking and Fingerprinting Protection; sites are also told not to sell or share your data (Global Privacy Control).
- New Website Data page (Settings > Advanced > Website Data) like Safari: your sites listed, Edit to remove one site's data, red Remove All Website Data.
- Privacy Report shows "Not enough data to generate a report" until something has been blocked, as Safari does.
- Safari anti-tracking: tracking codes (fbclid, gclid, msclkid and others) are now removed from links in Private Browsing, or everywhere with Advanced Tracking and Fingerprinting Protection set to All Browsing; Prevent Cross-Site Tracking now also stops bounce trackers, clears tracker cookies and blocks social and email trackers.
- Settings that now work: Block Pop-ups, Search Engine Suggestions, Safari Suggestions (bookmark, history and on-page matches while typing), Show Recent Searches, and Also Use in Private Browsing (turn it off to pick a separate Private Search Engine).
- Website pop-ups (alerts, confirmations, text boxes, site logins, drop-down lists, saved password/card/address choices, "leave page?") now appear as Safari-style glass alerts instead of Android dialogs.
- New Clear History sheet like Safari: pick Last hour / Today / Today and yesterday / All history, optionally close all tabs; it also clears cookies and site data of the sites visited in that time.
- The Reader font picker, Move to Tab Group and the bookmark long-press menu now use the same glass pop-up menu as Safari.
- Website permission choices (Camera, Microphone, Location: Ask / Deny / Allow) now open in Safari's glass pop-up menu.
- While a submenu is open, the menu behind it stays as a solid panel with greyed rows instead of fading away.
- The tab group pill now floats over the page with a soft shadow; the white strip and line under it are gone.
- New Settings switch "Force Enable Zoom" (on by default, like Safari): pinch to zoom works even on pages that try to block it.
- Text selection handles now look like Safari's: a thin blue line with a dot above the start and below the end, instead of Android-style drops.
- Swiping the address bar sideways now moves the page with your finger and slides the next or previous tab in beside it, like Firefox. Let go early and it slides back.
- Fixed a typo in the AutoFill code that stopped the last four builds from compiling.
- Menus: submenus (Arrange Tabs By, Move Tab, Sort By) now use Android's built-in shared-element morph: the row you tap grows into the submenu and the submenu shrinks back into that same row.
- Settings: AutoFill page (Use Contact Info, My Info, Credit Cards, Saved Credit Cards) — websites can now offer to save and fill your addresses and cards, kept encrypted on the phone.
- Settings: Downloads page (where files are saved, Remove Download List Items, and a list of your downloads you can tap to open).
- Settings: Open Links (In New Tab / In Background) and Close Tabs (Manually / After One Day / Week / Month) now open their own pages and work.
- Close All Tabs now takes you straight to the new Start Page, like Safari.
- Smoother page scrolling: on Android 14 and newer the web page now draws straight to the screen instead of being copied through the app on every frame.
- Tab overview: dragging a card near the top or bottom edge now scrolls the grid so you can move it to tabs off screen.
- Smoother scrolling: the app now asks the phone for its fastest screen refresh rate (it was running at 60 Hz on a 120 Hz screen).
- Tab overview: hold a tab card and drag it to move it to a new place (the menu closes as soon as you move; other cards slide aside; the new order is saved).
- Tab overview opens already scrolled to the current tab, so the page zooms straight into its card (it used to open at the top and then scroll down).
- Tab overview: the bottom bar no longer pops in after a card opens — it stays on screen during the zoom and cross-fades with the overview toolbar (iOS keeps the bar while the page zooms).
- Submenus now open exactly on the row you tapped (Arrange Tabs By was landing one row too low outside a Tab Group; Move Tab and Sort By measured the same way).
- Tab overview: page pictures on the tab cards are now saved and come back after the app restarts (was a letter/dot after every restart); closing a tab deletes its picture; private tabs are never saved.
- Submenus (Arrange Tabs By, Move Tab, Sort By) now open like iOS: the tapped row becomes the header and the panel grows out of it, a little wider than the menu, while the arrow turns from right to down; closing folds it back into the row.
- Tab overview: the page flying to/from its card now keeps the phone's rounded screen corners and rounds down to the card corners (was square).
- Extensions now runs real Firefox add-ons: Settings > Extensions lists installed add-ons with an on/off switch (tap a name to remove it); More Extensions opens addons.mozilla.org, and "Add to Firefox" there asks "Add …?" and installs it.
- Submenus (Arrange Tabs By, Move Tab, Sort By) now unfold downward out of the row you tapped and fold back into it, like the reference recording, instead of scaling in.
- Animations: the Arrange Tabs By, Move Tab and Bookmarks Sort By submenus now grow open and shrink closed (they used to pop in instantly), the menu behind them fades to grey, and the tab overview bottom bar slides/fades between the normal bar and Select Tabs (Done / Close Tabs).
- Import / Export work: Export saves "Safari Export.zip" (Bookmarks.html + History.json); Import reads that zip or a bookmarks file exported from Chrome, Firefox, Edge or Safari (folders kept) or a History.json. Settings for Websites pages now list each site you set yourself under "Other Websites" (tap to change, Edit to remove), like iOS.
- Hide IP Address "From Trackers" now does something real: every known tracker request is blocked by the engine (strict tracker blocking), so trackers never connect to you and never see your IP — even if Prevent Cross-Site Tracking is off.
- Settings for Websites now work like iOS: Page Zoom (50–300% for all sites), Request Desktop Website and Reader ("All Websites" switch), Camera / Microphone / Location (Ask / Deny / Allow) set the default every site uses unless that site has its own setting. Hide IP Address opens its Off / From Trackers page (look only).
- Top layout: scrolling near the top of a page now moves at normal finger speed (the gap under the address pill closes with your drag first, then the page scrolls) instead of twice as fast. Uses Firefox's own nested-scroll page view.
- Settings now really change the browser: Prevent Cross-Site Tracking, Fraudulent Website Warning and Not Secure Connection Warning switch the engine's tracker blocking, Safe Browsing and HTTPS-Only mode. New Advanced page (like iOS): Website Data (remove all), Advanced Tracking and Fingerprinting Protection (Off / Private Browsing / All Browsing), Block All Cookies, JavaScript on/off, Feature Flags.
- Settings: new "Feature Flags" row (bottom of Settings) opens the engine's about:config page — every hidden engine option, editable, like chrome://flags. Smooth scrolling was already on by default.
- Menus: the tab overview ••• menu, Bookmarks ••• menu, tab card long-press menu, tab group ••• menu, recently closed tabs and close-all menus now pop open and shrink closed like every other menu (they used to just appear).
- Menus: rows now show the iOS grey rounded press highlight while your finger is on them (no Android ripple) — tab overview ••• menu, Bookmarks ••• menu and every other glass menu.
- Top layout: the page now runs under the status bar and the floating address pill (no flat band); content starts below the pill only at the top of a page, a soft fade covers the status bar, and the scrolled-down domain sits in a small frosted capsule.
- Menus that used to appear instantly now animate: the long-press Back history list grows out of the Back button, and Safari Settings pages slide in and out like on iPhone.
- Selected text on web pages is now highlighted in the same light blue as on iPhone.
- Selecting text on a page now shows an iPhone-style bar above it (Copy, Find Selection, Look Up, and a › button for Select All, Share and Search Web) that pops out of the selection. You can switch back to the Android menu in Safari Settings > iOS Text Selection Bar.
- Top layout: no more flat white band behind the address bar. The page now slides up under the floating address pill when you scroll down, like on iPhone.
- Bottom and Top layouts: press and hold the Tabs button to open the ••• menu (New Tab, New Private Tab, Safari Settings), and the page menu now has a Safari Settings row too. The Bottom panel now has iPhone-style smooth corners.
- Top layout: tapping the address now types in a field at the top with a round X beside it, and the suggestions list runs down under it. Bottom layout: scrolling down now shrinks the bottom panel smoothly into the small website pill.
- Each release page now lists only what changed in that build, not every change since the app began.
- The Tabs setting now really changes the bar: Bottom puts the address and the Back, Forward, Share, Bookmarks and Tabs buttons in one big panel at the bottom, and Top moves the address to the top with the buttons in a separate bar at the bottom.
- Pages inside a tab group now show the thin grey line under the band that holds the group name, like on iPhone.
- Opening a tab from the all-tabs page (and opening the all-tabs page) now zooms the page picture to exactly where the real page sits on screen, so it no longer ends up the wrong size or shifted and jumps when the live page takes over.
- Closing the last tab in a tab group now deletes that tab group; you are taken back to your normal tabs. (Tab groups can still also be deleted from ••• > Manage Tab Groups > Edit > the group's ••• > Delete.)
- Recently Closed Tabs on the Start Page now look like iPhone: each closed tab is its own white rounded row showing just the title, with small gaps between rows.
- Opening and closing the all-tabs page no longer fades: the page itself shrinks into its card (and grows back) with no see-through double image, and the snapshot is taken fresh first so it shows the page you were just on.
- The tab group pill at the top of a page ("Test ›") now has the iPhone size and look: a bigger near-white capsule with 17-point name and grey arrow, placed like on iPhone, and it no longer shows over the Start Page.
- New "Safari Settings" row in the ••• menu opens a Safari settings page laid out like the iPhone one; picking a Search Engine (Google, Yahoo, Bing, DuckDuckGo, Ecosia) changes where address-bar searches go, the Private Browsing lock switch works, and Clear History and Website Data really clears them. Other switches on that page are saved but do not change anything yet.
- Long-press Back: a list of the pages behind you pops up over the bar (page title with its address under it, like on iPhone); tap one to jump straight back to it.
- Bottom bar now sits 34 points in from each side like on iPhone (it was closer to the edges); while you search, the field and X stretch out to the edges like iPhone.
- The ••• menu now opens right over the ••• button (its bottom lines up with the bar, like iPhone) with iPhone's row heights and thin separators, and the Back button and address bar lose their glass while it is open.
- Search suggestions look like iPhone's now: white background while you type, bigger bold grey section titles, the letters you typed in black and the rest grey, and the fill-in arrow points down to the field inside a thin circle.
- Bookmarks ••• menu: rows, ticks, icons and separators now sit exactly where iPhone puts them (bigger text, shorter rows, inset separators).
- Long-press a bookmark in the Bookmarks list: live preview of the site plus iPhone's menu (Copy, Open in New Tab, Open in Tab Group, Edit, Delete) instead of the plain Android menu.
- Tab screen ••• menu is now iPhone's glass menu (Manage Tab Groups, Select Tabs | Rename, Arrange Tabs By >, Copy Links, Add Bookmarks) over the ••• button; Arrange Tabs By opens a second panel on top with By Title / By Website.
- Opening All Tabs: the page now shrinks into its card (the blue tab screen is already behind it, the other cards and buttons fade in at the end), and tapping a card grows it back into the page, like iPhone. The bar's shrink to the small pill is quicker (like iPhone), and in Private it reads "site — Private".
- Long-press Back list now pops up and goes away instantly, like iPhone.
- Tab screen long-press menus are now iPhone's glass menus: long-press a card (Copy Link, Pin, Duplicate, Select Tabs, Move Tab > with a stacked group list, red Close Tab) under the lifted card; long-press ✓ (red Close All N Tabs over the ✓); long-press + (Recently Closed Tabs over the +).

## 0.8 — 2026-12-09
- Tapping the address bar: the address pill itself becomes the search field — it widens, rides up with the keyboard, the whole address is selected, Back fades away and ••• turns into the X. No second bar any more.
- Scrolling a page now shrinks the address pill itself into the small domain pill (Back and ••• fade away) and grows the same pill back, instead of swapping in a separate little pill. Like on iPhone.
- Private tab screen now keeps the light blue background like on iPhone (it was dark grey), and one Private tab shows as one big card.
- Long-press a Favorites tile on the Start Page: live preview of the site plus iPhone's menu (Copy, Open in New Tab, Open in Tab Group, Edit, Share, Delete).
- Bookmarks: "Sort By" opens iPhone's sort list (None, Date Added, Name, Address) on top of the menu, and "Select Bookmarks" lets you tick bookmarks and delete them with the red trash button (or make a new folder), like on iPhone.
- Bookmarks ••• menu now looks like iPhone's: white glass menu in three groups (Sort By with the current choice under it, Show Folders on Top / Large, Compact / New Folder).
- Tab Groups sheet: new "New Tab Group with N Tabs" button puts the tabs you have open into a new group, like on iPhone.
- When there is only one tab, the tab screen shows it as one big card in the middle, like on iPhone.
- "Close All Tabs" now asks in a small bubble over the ✓ with just the red button (tap anywhere else to cancel), like on iPhone.
- Long-pressing a tab card now lifts it a little and dims the other tabs while its menu is open, like on iPhone.
- Searching tabs now works like on iPhone: the "Search Tabs" field sits just above the keyboard, the tabs behind it go
  blurry until you type, then only the matching tabs show. The X clears what you typed first, and closes search on the next tap.

## 0.7 — 2026-12-09 (copied from new iPhone captures)
- Deleting a Tab Group that still has open pages now asks first ("Are you sure you want to permanently delete …?"),
  with a red Delete button. An empty group is deleted straight away, like on iPhone.
- Long-press the blue ✓ in the tab overview: "Close All N Tabs", then a confirm, then you get a fresh Start Page.
- Long-press the + in the tab overview: a "Recently Closed Tabs" list; tap one to reopen it.
- Swipe a tab card to the left to close it.
- Long-press a tab card: Copy Link, Pin Tab, Duplicate Tab, Select Tabs, Move Tab (to another group or a new one), Close Tab.

## 0.6 — 2026-12-09
- Long-press a picture: new "Copy" and "Share…" copy or share the picture itself, done the way Firefox does it (the picture
  is fetched by the browser engine, kept in a private cache folder that is emptied each start, and handed out safely).
- Search suggestions are now fetched by the browser engine, as in Firefox, and are not fetched at all in Private Browsing
  (Firefox's default).
- Private Browsing blocks screenshots and screen recording while it is open, as Firefox does by default.
- History only records pages you actually opened (not hidden frames inside pages, not error pages), as Firefox does.

## 0.5 — 2026-12-09
- Tabs keep their history like Firefox: each tab's Back/Forward list and scroll position (GeckoView session state) is
  saved on the phone and restored when the tab is opened again after the app restarts, and after a page crash.
- Downloads now run like Firefox's: a foreground download service with a "Downloading <file>" notification and progress
  bar (keeps going if you leave the app), then "Download complete". Files go to the phone's Downloads folder.
- "Download Image" / "Download Linked File" now download through the browser engine itself, so files that need you to be
  logged in download correctly; private tabs download privately.
- Pages that fail to load now show FIREFOX'S OWN error pages (copied from Mozilla's android-components error-pages
  component, with its pictures and its text in every language Firefox ships): no internet, site can't be found, timed out,
  bad certificate, HTTPS-only and the rest, each with Try Again.
- Copied from Mozilla's GeckoView example browser: "a script on this page is slowing things down" Wait / Stop prompt,
  pages that draw under the camera cut-out, full-screen videos that turn to landscape, visited links shown in their
  visited colour, camera/mic requests refused straight away if Android's permission was refused, and site requests for
  device storage, cookie access, protected video and VR now ask you instead of being silently ignored.
- Website Settings > Location now really changes what the site gets (the engine remembers its own answer, so the setting
  is passed to it, as Firefox does).

## 0.4 — 2026-12-09
- Reader view is now FIREFOX'S OWN reader (Mozilla's readerview web extension, copied unchanged): it reads the page you
  already have open, so logged-in and script-built pages work. "Show Reader" only lights up when Firefox says the page
  can be read. Themes Light / Sepia / Dark, fonts Sans-serif / Serif, and the A buttons change Reader's text size.
- Website pop-ups and pickers now work, using GeckoView's own prompt code from Mozilla: alert / confirm / text boxes,
  dropdown lists, file uploads, date / time / colour pickers, site logins, "leave this page?", resend form, pop-up windows.
- Save Password: asks "Save password for <site>?"; saved logins fill in automatically (picker when there are several).
  Stored encrypted on the phone (Android Keystore).
- Selecting text shows Copy / Select All / Search (GeckoView's built-in selection toolbar).
- Full-screen video hides all bars; Back leaves full screen.
- Website Settings "Request Desktop Website" now applies every time you visit that site; "Use Reader Automatically" opens
  Reader by itself on that site.
- Privacy Report row opens a real Privacy Report: trackers blocked this week + every tracker blocked on this page.
- Removed: my own re-download Reader and the Highlights "summary" (it was not a real summary).

## 0.3 — 2026-12-09
- Animations everywhere (iOS timing curves, durations measured from the iOS 26.5 screen recording): menus grow out of the
  button you tapped, sheets slide up, alerts settle into place, the search field and Find bar rise from the bottom, the
  tab overview zooms in and out, swiping tabs slides the new page in, Reader cross-fades, the Back/Forward capsule grows,
  and the loading line moves smoothly.
- Bottom bar shrinks to a small domain pill when you scroll down the page and comes back when you scroll up or tap it.
- New screens: Highlights card in the page menu (Not Now / Turn On; when on, the page menu shows a short Summary of the
  article), Select Tabs in the tab overview (Close N Tabs), first-time search intro card.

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
- Opening the tab overview now shrinks the page slightly past its card and settles back, like iOS; the tab-group ••• menu is now a glass menu beside its button.
- Closing a tab in the tab overview now slides the remaining cards into the empty space instead of jumping, timed from the iPhone recording.
- When the second-last tab is closed, the last card now grows into the big centred card instead of snapping, like iOS.
- Closing search on a page now squeezes the bar into a small centred website-name capsule before it widens back into the full address bar, like iOS.
- The Tab Groups sheet now rises in about a third of a second, matching the iPhone timing.
