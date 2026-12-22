# Extreme Experience 0.45.0

## Visual reference

[Raycast](https://raycast.com/), inspected using the [full-page reference](https://swipefile.design/ref/raycast-dark).

The design follows the reference's floating navigation, near-black canvas, diagonal coral light, large editorial typography, command search, and tinted product panels. Original Extreme artwork and working account data replace Raycast's branding and marketing content. The previous sidebar layout and `consumer.css` are no longer loaded.

The visual system covers Home, customers, device support, connections, trials, payments, app branding, setup editors, account entry, dialogs, and owner administration. Inter is self-hosted with its SIL Open Font License. Light appearance and reduced-motion preferences are supported.

## Connection reliability

The server retains bounded verified-continuation quotas and the explicit recovery lifecycle. Approved delivery now has separate per-installation and IP budgets, so retries made while waiting for approval cannot exhaust the allowance needed to finish an approved connection. App 2.0.145 includes retained recovery delivery state, server retry timing, and live-notification failure backoff. Websocket errors now reach the retry handler; authentication failures wait at least 60 seconds, and network hints cannot bypass failure backoff.

An approval is not presented as a confirmed connection. The server must receive the device check-in to confirm completion. No claim is made that all network failures are preventable.

## Deployment and verification

The installer requires an unchanged captured 0.44.0 baseline and the reviewed Enrollment.php hash. It backs up HTML, version, and Enrollment.php, updates the retry phase budgets, and publishes immutable `/assets/experience-0.45.0/` assets. Inter font and license are included. The prior bundles remain available for open sessions and rollback. Rollback restores all three backed-up files.

Browser checks cover 28 desktop/mobile views, search, customer/device journeys, light appearance, explicit owner restore, conflicting candidates, and reseller restrictions. Payment and connection simulations are labeled synthetic test fixtures, not live transactions. Android rollout is verified separately from website deployment.
