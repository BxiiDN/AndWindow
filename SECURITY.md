# Security

Please report vulnerabilities through [a private security advisory](https://github.com/BxiiDN/AndWindow/security/advisories/new), not in a public issue.

What matters most here: a guest escaping from QEMU into the app's sandbox, another app reaching the machine's screen or control socket, and a download being accepted from the wrong place or with the wrong content. `docs/AUDIT.md` describes how these are handled and what is not covered.
