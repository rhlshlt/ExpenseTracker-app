# V2-10. Version and release plan

## 1. Current state (checked 21 December 2026)

| Item | State |
|---|---|
| Version | 0.9.2 (tag `v0.9.2`, public on the install page) |
| Branches | `main` only, in sync with GitHub |
| Uncommitted work | The V2 documents in `docs/v2` |
| Stash | `stash@{0}`, unfinished bill photos. Kept; not part of V2. |
| Tags | `dev-build` (rolling test build), `v0.9.0`, `v0.9.1`, `v0.9.2` |
| Commit style | Conventional commits (`feat:`, `fix:`, `docs:`) with the co-author line |
| Release | Tag on a green commit → signed on GitHub → `EvenUp.apk` on the public repository → `version.txt` ([13](../13-release-plan.md)) |

## 2. Version

**0.10.0** (D-10). A minor step, because it adds features and a database change while friends are still testing. 1.0.0 comes after the two-week trial with friends. Bug fixes during V2 testing: 0.10.1 and so on.

## 3. Branches (D-11)

- `main` stays the stable branch. It's never committed to directly during V2; each phase arrives by merge once its build passes. Released versions are tags, so `v0.9.2` can always be rebuilt.
- Branch per phase: `feat/v2-permissions`, `feat/v2-members`, `feat/v2-group-modes`, `feat/v2-new-entry`, `feat/v2-recovery`, `feat/v2-reports`, `feat/v2-analytics`, `feat/v2-quality`.
- The documents go on `docs/v2-design`, then merge first.
- Merges: through a pull request on GitHub, so the build runs before merging. Nothing is merged with a failing check.
- Server migrations run on Supabase only after their phase is merged, and only with your OK.

## 4. Safety rules

- No passwords, keys or tokens in commits (Gitleaks on every push).
- Every Room change has a migration and a test; every server migration has a down file and tests.
- Never force-push `main`; never delete tags.
- The stash and any uncommitted work are left alone.

## 5. Release checklist for 0.10.0

1. All phases merged; every workflow green on `main`.
2. Server 0008 and 0009 run; `live_check` all OK.
3. Release notes in English and Hindi: what's new, "make a Drive backup first", "update every phone in a group".
4. Update over 0.9.2 on your phone: entries, groups and balances unchanged.
5. Tag `v0.10.0` → Release workflow → publish `EvenUp.apk` → check the public download → `version.txt` = 0.10.0.
6. Check that 0.9.2 shows the update notice.
