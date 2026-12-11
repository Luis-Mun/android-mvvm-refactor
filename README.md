# Android MVVM Refactor

An inventory-tracking Android app (Java) refactored from a single-Activity, raw-SQLite design into a layered **MVVM** architecture with **Room**, **LiveData**, and a repository layer.

The original app (`FirstApp_LuisMunoz`, built for SNHU CS-360) did everything inside two Activities: SQL calls, validation, SMS permission handling and list refresh. This repo shows the same functionality reorganized so each layer has one job and the business logic is unit-testable without a device.

> **Original vs. enhanced:** the app as first submitted in CS 360 is kept unchanged in [`original-cs360/`](original-cs360/). Everything else in this repository is the enhanced version built in CS 499. The ePortfolio is at https://luis-mun.github.io/.

## What the app does

- Register / log in (passwords are stored as salted PBKDF2-HMAC-SHA512 hashes; 5 failed logins lock the form for 30 seconds)
- Each user has their own inventory; the database enforces one item per name per user and no negative quantities
- Upgrading from the original CS 360 app imports its accounts and items (hashing the old plain-text passwords) and deletes the old file ([database design](docs/database.md))
- Add, increment/decrement, and delete inventory items shown in a 2-column grid
- Send an SMS alert when an item's quantity reaches 0 (asks for the alert phone number and the `SEND_SMS` permission at that moment, then reports whether the text was really sent)
- Set the alert phone number and log out from the overflow menu
- Search items by name prefix, sort by name or quantity, and see the lowest-stock items at a glance
- Adding an item that already exists (ignoring case and spaces) adds to its quantity instead of creating a duplicate row

## Architecture

```
View (Activity, XML, Adapter)  ->  ViewModel  ->  Repository (interface)  ->  Room DAO  ->  SQLite
```

| Layer | Package | Responsibility |
| --- | --- | --- |
| View | `ui.login`, `ui.main` | Render state, forward taps, own Android-only work (Toasts, SMS permission) |
| ViewModel | `MainViewModel`, `LoginViewModel` | Validation, app logic, observable state; survives rotation; no `Context` |
| Repository | `data.repository` | Single source of truth; runs DB work off the main thread |
| Data | `data.dao`, `data.database` | Room entities, DAOs, database |
| Model | `model` | `Item`, `User` |
| Inventory index | `inventory` | `InventoryIndex`: `HashMap` lookups, `TreeMap` prefix search, min-heap for lowest stock ([benchmark](docs/benchmark.md)) |
| Utils | `utils` | `Validator`, `PasswordHasher`, `Event`, `SmsNotifier`, `AlertSettings`, `AppConfig` |

See [docs/architecture.md](docs/architecture.md) for a diagram and [docs/refactor-notes.md](docs/refactor-notes.md) for a before/after of what moved where.

## Tech stack

Java 11 · AndroidX AppCompat · RecyclerView (`ListAdapter` + `DiffUtil`) · Lifecycle ViewModel + LiveData · Room 2.6 · JUnit 4

## Build and run

1. Open the project folder in Android Studio (a recent stable release; the project uses AGP 9.x and Gradle 9.x via the wrapper).
2. Let Gradle sync, then run on an emulator or device with API 34+.
3. Register an account on the login screen, log in, and add items.

SMS sending only works on a device/emulator that supports telephony. The alert recipient is set in the app (menu > Alert phone number) and stored in private SharedPreferences.

## Tests

```bash
./gradlew testDebugUnitTest          # 56 JVM unit tests (ViewModels, index, validation, hashing, lockout)
./gradlew connectedDebugAndroidTest  # DAO, constraint, migration, legacy-import and login tests + benchmarks, needs a device/emulator
```

- `MainViewModelTest`, `LoginViewModelTest`: use in-memory fake repositories, no Android required
- `ValidatorTest`, `PasswordHasherTest`: pure Java
- `ItemDaoTest` (instrumented): real Room against in-memory SQLite

A manual test checklist (rotation, persistence, error handling) is in [docs/testing.md](docs/testing.md).

## Screenshots

Add screenshots to `screenshots/` after running the app (login, inventory grid, low-stock SMS prompt) and link them here.

## Known limitations / future work

- Callbacks + executor instead of coroutines/Flow, to keep the project in Java
- The search index is rebuilt on the main thread whenever the data changes (about 16 ms at 1,000 items, 260 ms at 100,000); very large inventories would need incremental updates or a background rebuild
- The login lockout is in memory and resets when the app restarts (the password hash is the real protection)
