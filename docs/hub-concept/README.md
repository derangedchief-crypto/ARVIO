# Extreme Hub — design review

[Home and profile revisions](home/index.html): 01–05 show profile management, illustrated cards, PIN, avatar selection and phone editing. 06–19 show Home sections, 20–21 phone Home. Portraits are sample Pravatar images. The shortcuts and All rows picker are proposals. Build the picker from each profile’s enabled, populated rows, including provider-specific and custom catalogs. The examples illustrate layout, not actual availability, dates, schedules or rankings.

Open `index.html` locally. The combined gallery opens on the six-digit activation field. Use the selectors, swipe, or the left and right arrows. Images 1–4 illustrate first launch, activation, submission and Home. Other screens show alternate states, not mandatory steps. Trial and renewal offers depend on the branded build and provider. The digits are illustrative. Returning customers with verified access do not re-enter a code on every launch.

Reference: `PrimaryActivationGate`, `XtreamGateScreen` and `XtreamGateViewModel` enforce the primary flow. `JellyfinGateScreen` automatically skips on-demand setup. Account linking in Settings and profile PINs are separate from device activation.

JPGs are independent design concepts outside the Android source sets. Film and series artwork is from TMDB for mockup purposes. Sample accounts, QR patterns, codes and availability are illustrative.

## Navigation intent

- Home opens on Resume when progress exists. Otherwise show a featured title with Details as the primary action. One Down moves directly to the first content row. The top navigation should not intercept horizontal movement within a row.
- White outlines indicate remote focus on artwork. Red underlines mark the current destination. Preserve the focused item and scroll position on Back. Live TV goes to the existing TV destination.
- On phones, keep destinations at the bottom and present controls at touch sizes. Use the same playback actions in landscape, with larger hit targets.
- Playback menus overlay the picture. Back closes the topmost menu before dismissing controls. Only show seek thumbnails when available.
- Display account, trial, provider and payment actions only when permitted by existing state. Screen numbers are for review, not a required sequence.

## Implementation checks

Compare the same device and catalog against staging: cold launch to first usable row, time to first visible artwork, remote press to focus change, dropped frames while holding Right, and Resume to first frame. Record cold and warm results separately. Reuse cached rows and existing artwork, reserve dimensions before loading, and avoid starting a trailer or image request for each title passed during rapid navigation. These are design goals, not measured results.
