# AdGuard FingerprintingBlocker

Unmodified development userscript, version 1.0.0, downloaded 2026-12-10:
https://adguardteam.github.io/FingerprintingBlocker/fingerprintingblocker.user.js

Source and build instructions: https://github.com/AdguardTeam/FingerprintingBlocker
License: LGPL-3.0; see LICENSE.LGPL-3.0 and LICENSE.GPL-3.0.
The upstream metadata's Preact @require is resolved locally by background.js.
defaults.js is Safari26's separate settings prelude; the upstream script is unchanged.
bundled.js combines the local GM shim, Preact, defaults and the unchanged upstream script into one closure for
Firefox scripting MAIN-world registration at document_start (no eval, runtime CDN fetch or DOM script element).
Reproduce: node tools/userscripts-check.js <mounted-output-directory> --write-bundle

Preact 8.2.6, copyright 2017 Jason Miller, MIT license (LICENSE.preact):
https://github.com/preactjs/preact/tree/8.2.6
https://cdnjs.cloudflare.com/ajax/libs/preact/8.2.6/preact.min.js

The upstream script retains its embedded Microsoft/Apache-2.0 and base64/MIT notices.
This archived script covers page APIs, not workers. Small canvases intentionally bypass faking.
