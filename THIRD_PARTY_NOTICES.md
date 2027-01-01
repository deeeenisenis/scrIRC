# Third-party components in scrIRC

scrIRC is distributed under the MIT License (see `LICENSE`). The app and the IRC engine include the following third-party components. All of them use permissive licenses compatible with MIT. Full license texts and notices are bundled in the `licenses/` directory.

## Runtime components

| Component | Version | License | Used in |
|---|---|---|---|
| Kotlin standard library, kotlinx.coroutines | 2.3.20, 1.10.2 | Apache-2.0 | `:app`, `:irc-engine` |
| AndroidX: core-ktx, activity-compose, lifecycle | 1.18.0, 1.13.0, 2.10.0 | Apache-2.0 | `:app` |
| Jetpack Compose (BOM 2026.03.01): UI 1.10.6, Material 3 1.4.0 | — | Apache-2.0 | `:app` |
| AndroidX DataStore (Preferences) | 1.3.0 | Apache-2.0 | `:app` (settings storage) |
| AndroidX Room (runtime, ktx, compiler) + SQLite | 2.8.5 | Apache-2.0 | `:app` (local chat history, `ChatRepository`) |
| KICL (Kitteh IRC Client Library) | 9.0.0 | MIT | `:irc-engine` (`licenses/kicl/LICENSE.txt`, `licenses/kicl/NOTICE.txt`) |
| Netty (multiple modules, transitive via KICL) | 4.1.104.Final | Apache-2.0 | `:irc-engine` |
| MBassador (transitive via KICL) | 1.3.1 | MIT | `:irc-engine` |
| Guava `listenablefuture` (transitive) | 1.0 | Apache-2.0 | `:app` |
| Okio (transitive) | 3.17.0 | Apache-2.0 | `:app` |
| kotlinx.serialization core (transitive) | 1.7.3 | Apache-2.0 | `:app` |
| Kotlin atomicfu (transitive) | 0.28.0 | Apache-2.0 | `:app` |
| JetBrains annotations, JSpecify | 23.0.0, 1.0.0 | Apache-2.0 | `:app` |

## Build-time and test components

| Component | Version | License | Used in |
|---|---|---|---|
| KSP (Kotlin Symbol Processing) | 2.3.16 | Apache-2.0 | build only (`kspDebugKotlin`) |
| Checker Framework `checker-qual` | 3.43.0 | MIT | compile only (`:irc-engine`) |
| JUnit | 4.13.2 | EPL-1.0 | unit tests only |

## Fonts and icons

| Component | Version | License | Used in |
|---|---|---|---|
| Google Sans Flex font | — | SIL Open Font License 1.1 | `:app` (`licenses/google-sans/OFL.txt`, `licenses/google-sans/TRADEMARKS.md`) |
| Material Icons (Outlined), `material-design-icons` | 4.0.0 | Apache-2.0 | `:app` (`res/drawable/ic_*.xml`; `licenses/material-icons/LICENSE.txt`) |

## Notes

- AndroidX libraries pulled in transitively (annotations, collection, graphics, emoji2, profileinstaller, savedstate, window and others) are licensed under Apache-2.0.
- `licenses/kicl/NOTICE.txt` also contains notices and licenses for components embedded in KICL (MBassador, Netty, Guava).
- Exact transitive versions are locked by Gradle and checked before release. The full license texts and notices in `licenses/` are included with release builds.
