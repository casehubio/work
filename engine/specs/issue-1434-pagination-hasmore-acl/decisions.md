## D1: Fix strategy for hasMore inaccuracy after ACL filtering

**Choice:** Over-fetch with conservative hasMore
**Alternatives:**
- Pre-resolve accessible IDs into DB query — correct but requires SPI changes to CaseInstanceQuery + 4 repository implementations (M-scale)
- Document as best-effort — doesn't fix the data-loss UX bug
- Count query — existing count() doesn't respect ACL; fixing it is the same work as pre-resolve
**Rationale:** The error direction matters: false `hasMore = false` causes users to miss data; false `hasMore = true` just produces an extra empty page. Over-fetching (2x + 1) fixes the common case with zero SPI changes — one method, S-scale.
**Trade-offs:** Under heavy ACL filtering (>50% rows filtered), the client may get an extra empty final page. Acceptable for pagination UX.
**Sources:** CaseService.java:154 (listCases), AccessControlProvider interface, CaseInstanceQuery.java
**Exploration:** quick
**Status:** captured
