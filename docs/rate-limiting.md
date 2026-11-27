# Rate limiting

Configure `APP_TRUSTED_PROXIES` with the literal IP addresses or CIDRs of the
reverse proxies that connect to the app. For example, set
`APP_TRUSTED_PROXIES=192.0.2.10,2001:db8:12::/64` for those proxy ranges.
An empty setting uses the connection address and ignores forwarding headers.

Each trusted proxy must append its actual peer address to a single
`X-Forwarded-For` header. The app walks that chain from right to left and uses
the first untrusted address. Keep framework and container forwarded-header
rewriting disabled so the rate limiter can verify the direct peer address.

Login, registration, Google sign-in, verification, resend, reset and refresh
return HTTP 503 with `Retry-After: 5` when Redis is unavailable.
Logout remains available so users can revoke sessions during an outage.
