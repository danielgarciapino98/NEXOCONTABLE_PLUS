# Security Summary

**Reviewed Files**: 14
**Issues Resolved**: 5

### Issues Resolved
| Area | File | Line | What Was Happening | Impact | Status | How It Was Fixed |
|---|---|---|---|---|---|---|
| Repository Access Control | `app/src/main/java/com/example/data/repository/NexoRepository.kt` | 91 | Privileged inventory, pricing, settings, backup, and user-management calls relied on ViewModel checks without enforcing caller admin role inside the repository layer. | Medium | Fixed | Added `requireAdminCaller(...)` verification across admin-only repository methods to block non-admin callers. |
| ZIP Decompression Bounds | `app/src/main/java/com/example/data/backup/BackupManager.kt` | 48 | Restoring a `.zip` backup read ZIP entries with unbounded `readBytes()` loops without entry count or byte caps. | Medium | Fixed | Added `readZipEntryBounded(...)` enforcing maximum entry count (`500`), per-entry byte limit (`32 MB`), and cumulative decompressed byte limit (`128 MB`). |
| Update URL & Redirect Validation | `app/src/main/java/com/example/core/AppUpdateManager.kt` | 293 | Remote update fetches and APK downloads checked `url.startsWith("https://")` without validating resolved URL schemes or HTTP redirects. | Medium | Fixed | Added `validateHttpsUrl(...)` and manual redirect checking (`MAX_REDIRECTS = 5`) so every initial URL and redirect target must use `https` with a non-blank host. |
| Hardware Scanner Auth Gate | `app/src/main/java/com/example/MainActivity.kt` | 155 | `dispatchKeyEvent` forwarded HID scanner barcodes before confirming an authenticated user session, and startup requested all dangerous permissions eagerly. | Low | Fixed | Gated `dispatchKeyEvent` scanner routing on `AuthGateState.Authenticated`, removed unused `BLUETOOTH_ADVERTISE`, and deferred permissions to contextual runtime launchers. |
| Expense Mutation Ownership & Shift Lock | `app/src/main/java/com/example/data/repository/NexoRepository.kt` | 817 | Expenses lacked guarded edit/delete operations tied to shift state and author ownership. | Medium | Fixed | Added transactional `updateExpense` and `deleteExpense` enforcing open-shift lock, author ownership for Sellers, and atomic `CashMovementEntity` synchronization. |

### Safeguards Verified
| Area | File | How It's Protected |
|---|---|---|
| Local Authentication & PIN Hashing | `app/src/main/java/com/example/core/SecurityUtils.kt` | User passwords and admin PINs are hashed with salted PBKDF2-HMAC-SHA256 before storage in Room. |
| Backup Integrity Verification | `app/src/main/java/com/example/data/backup/BackupManager.kt` | Exported backups include canonical SHA-256 checksums verified prior to destructive database replacement. |
| Network & Manifest Permissions | `app/src/main/AndroidManifest.xml` | Restricts backups (`android:allowBackup="false"`), scopes `FileProvider` sharing, and requests Camera, Bluetooth, and Notifications contextually on demand. |
| Per-User Alert Isolation | `app/src/main/java/com/example/data/local/SessionPreferences.kt` | Scopes alert seen/dismissed states per active username so a Seller dismissing an alert cannot suppress Owner alerts. |

## PoC Verification

### Unbounded Backup ZIP & Non-Admin Repository Calls

#### Summary
| Field | Value |
|---|---|
| Issue Type | Missing Role Enforcement & Unbounded Decompression |
| Impact | Medium |
| Affected File | `app/src/main/java/com/example/data/backup/BackupManager.kt:48` / `app/src/main/java/com/example/data/repository/NexoRepository.kt:91` |
| Test Scenario | Calling `repository.saveProduct(...)` while logged in as a `SELLER` without admin privileges, and passing a ZIP containing >500 entries or >32 MB decompressed bytes to `backupManager.validateBackupZip(...)`. |

#### How It Was Fixed
`NexoRepository.requireAdminCaller(...)` resolves the caller against stored user accounts before performing admin-only writes, while `BackupManager.readZipEntryBounded(...)` counts entries and bytes chunk-by-chunk and aborts before excessive allocation.

#### Step-by-Step Trace
| Step | What Happens in the Code | Outcome |
|---|---|---|
| 1 | A `SELLER` account invokes an admin repository mutation (`saveProduct`, `closeShift`, `createSellerUser`) | Execution reaches `requireAdminCaller(...)` at `NexoRepository.kt:91` |
| 2 | Caller role does not match `ADMIN` | Returns `Result.failure(IllegalAccessException(...))` cleanly |
| 3 | A crafted `.zip` exceeding 500 entries or 32 MB per entry is passed to `validateBackupZip(...)` | `readZipEntryBounded(...)` at `BackupManager.kt:48` aborts immediately and rejects the archive |

#### Conclusion
**Fix Verified** - Non-admin repository writes, unauthenticated HID scans, non-HTTPS update redirects, and oversized backup archives are reliably rejected without modifying app data or stability.
