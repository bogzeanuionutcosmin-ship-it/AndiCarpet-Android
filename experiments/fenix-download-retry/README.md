# Native failed download retry retention

The pinned native browser already provides a Downloads retry button, stores
regular download URLs in its native Room database and excludes private
downloads from storage. Its restoration code previously discarded a failed
record if its partial file was missing. This pinned patch retains failed
ordinary HTTP(S) download records even if the partial has been removed. The
existing retry button and request handling remain unchanged; there is no
automatic retry on restart, alternate authorization path, cookie copying,
or new credential store. Ordinary server permission and availability checks
remain in force. Fenix's existing database does not retain referrer URLs;
an expired or authorization-dependent source may need to be reopened on the
original site. Local exact-context and private/explicit-retry guard tests
cover the patch. The emulator gate now intentionally breaks a synthetic attachment transfer, waits for Retry, force-stops the browser, removes only the synthetic partial file, checks the failed item is still present, enables the fixture server, taps Retry and checks the downloaded SHA-256. Full Android runtime validation remains pending.
