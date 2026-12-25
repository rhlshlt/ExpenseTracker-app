# HisaabSaathi

An Android app for personal and shared expenses. It works offline, encrypts everything before it leaves the phone, and costs nothing to run for a small group.

**Status:** phase 5, groups. See [what is done and what is left](docs/11-progress.md), the [roadmap](docs/06-roadmap.md) and the other [design documents](docs/README.md).

## Building

There is no need for Android Studio. GitHub builds every push; see [Repository, build and workflow](docs/05-repository-and-workflow.md).

| Check | Runs on |
|---|---|
| Unit tests, screen tests, screenshots, code checks, test app | Every push |
| Encrypted storage tests on an Android emulator | Changes to `core/data` |
| Search for passwords and keys | Every commit on the PC, and every push |

## Modules

| Module | Contents |
|---|---|
| `app` | Entry point and navigation |
| `core/domain` | Money rules, in plain Kotlin |
| `core/data` | Encrypted database |
| `core/ui` | Theme and shared components |
| `feature/personal`, `feature/groups`, `feature/settings` | Screens |

More modules are added when their phase starts.

## Credits

Icons are from [Material Icons](https://github.com/google/material-design-icons) by Google, under the Apache License 2.0.
