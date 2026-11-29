# Database design (Milestone Four)

## Schema (Room, version 2)

```sql
users (id INTEGER PRIMARY KEY AUTOINCREMENT,
       username TEXT NOT NULL COLLATE NOCASE,          -- UNIQUE index: "Luis" = "luis"
       password_hash TEXT NOT NULL)                    -- scheme$iterations$salt$hash

items (id INTEGER PRIMARY KEY AUTOINCREMENT,
       owner_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
       name TEXT NOT NULL COLLATE NOCASE,
       quantity INTEGER NOT NULL)                      -- triggers reject quantity < 0

UNIQUE INDEX items(owner_id, name)   -- one "Apples" per user, ignoring case
INDEX        items(owner_id, quantity)
```

The exported schemas are in `app/schemas/` (version 1 and 2). Room cannot declare `CHECK`
constraints, so `Migrations.createQuantityTriggers` adds `BEFORE INSERT/UPDATE` triggers that
abort on a negative quantity. They are created both for new installs (`onCreate` callback) and by
the migration, so every database has them.

| Finding in the code review | Fix |
| --- | --- |
| Plain-text passwords | Salted PBKDF2-HMAC-SHA512 (220,000 iterations), scheme and iterations stored per hash |
| Quantity stored as TEXT, no checks | `INTEGER NOT NULL` plus negative-value triggers |
| Every account shared one inventory | `owner_id` on every item; every DAO query, update and delete filters on it |
| Duplicate rows for the same name | `UNIQUE(owner_id, name)` with a case-insensitive collation |
| `onUpgrade` dropped both tables | `MIGRATION_1_2`, run by Room in one transaction |
| Old `AppDatabase.db` with plain-text passwords left on the device | `LegacyDatabaseImporter` imports it once, hashing passwords, then deletes it |
| Backups could include the password database | `data_extraction_rules.xml` excludes all databases and the alert phone number from cloud backup and device transfer |
| Unlimited login attempts | 5 failures lock the form for 30 seconds (`LoginViewModel`) |
| "User already exists" for every failure | Separate messages for duplicate users, duplicate items and storage errors |

## Upgrading from version 1 (`Migrations.MIGRATION_1_2`)

1. Rename the old tables, create the new ones under their final names.
2. Copy users in registration order. If version 1 held "Luis" and "luis", keep the first.
3. Copy items, assigning them to the first registered user (version 1 items had no owner).
   Names that differ only by case are merged by adding their quantities; negative values become 0.
4. Recreate the indexes and triggers, drop the old tables.

Room validates the result against `2.json`. If any statement fails, the transaction rolls back
and the version 1 data is untouched (`MigrationTest.failedMigration_rollsBackAndKeepsVersion1Data`).

## Importing the original app (`LegacyDatabaseImporter`)

The CS 360 app used `AppDatabase.db` with columns `users(username, password)` and
`items(id, itemName, itemQuantity TEXT)`. On first start, the import runs on the database
thread before any login: passwords are hashed with new salts, text quantities are parsed
(unreadable or negative become 0), case-duplicate names are merged, and items go to the first
account. All of it runs in one transaction; the legacy file is deleted only after the commit, and
kept for a retry if anything fails.

Verified on the emulator by installing the original APK, creating data, then installing this
version over it:

```
before: users [('luis', 'secret1')]
        items [(1, 'Apples', '0'), (2, 'Apples', '0')]
after:  users [(1, 'luis', 'pbkdf2-sha512$220000$542ilD6...')]
        items [(1, 1, 'Apples', 0)]
        files: inventory.db, inventory.db-shm, inventory.db-wal   (AppDatabase.db deleted)
```

The first run of this check failed safely: the original columns are `itemName` and
`itemQuantity`, not `name` and `quantity`. The importer logged the error, changed nothing and
kept the file; after the fix, the next start imported it.

## Choosing the password hashing setting

OWASP's Password Storage Cheat Sheet lists PBKDF2-HMAC-SHA256 with 600,000 iterations and
PBKDF2-HMAC-SHA512 with 220,000 as "equivalent in the defense they provide"
(SHA-256 is the one marked recommended because it is the most widely supported). Every login pays this cost, so it was
measured (`PasswordHashingBenchmarkTest`, Pixel 6 emulator, several runs):

| Setting | Time per login |
| --- | ---: |
| PBKDF2-HMAC-SHA256, 120,000 (Milestone Two) | about 0.6 s |
| PBKDF2-HMAC-SHA512, 220,000 (chosen) | about 0.85 to 0.9 s |
| PBKDF2-HMAC-SHA256, 600,000 | about 1.9 to 3.2 s |

The chosen setting meets the recommendation with roughly half the wait. Hashing always runs on
the database thread, never the main thread. Hashes from Milestone Two (`pbkdf2$120000$...`) still
verify and are replaced with the new setting the next time that user logs in
(`UserRepositoryTest`).

## Known limitations

- The login lockout lives in memory, so restarting the app resets it. It only slows guessing
  through the app; the slow salted hash is what protects a copied database file.
- Version 1 accounts whose usernames differed only by case are merged into the first one.
