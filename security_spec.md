# LandGov Firestore Security Specification

## 1. Data Invariants
1. **Default Deny**: Any unmatched Firestore path must be denied read and write access.
2. **PII Isolation**: User email/phone live in `/users/{userId}/private/info` and parcel ownership lives in `/landRecords/{recordId}/ownership/details`. Neither is readable via blanket `isSignedIn()`.
3. **Self-Assigned Role Prevention**: A user creating `/users/{userId}` can only set `role: 'CITIZEN'` (unless already a verified Official). Only an Official can approve `role: 'OFFICIAL'` or write `/admins/{userId}`.
4. **Verified Auth for Writes**: All client mutations require `request.auth != null && request.auth.token.email_verified == true`.
5. **Immutable Identity & Timestamps**: Owner/applicant/complainant UID fields must equal `request.auth.uid` on create and cannot change on update. `createdAt` / `updatedAt` / `timestamp` fields are validated against `request.time`.
6. **Terminal State Locking**: Once an application or complaint reaches `APPROVED` or `REJECTED`, citizens cannot mutate it; only Officials can override.
7. **Scoped List Queries**: `allow list` on `applications`, `complaints`, `documents`, and `users` enforces `isOfficial()` or ownership against `resource.data`.
8. **No Shadow Fields or Oversized Strings**: Every validation helper checks `keys().hasAll(...)`, `keys().hasOnly(...)`, types, list `.size()` bounds, and string `.size()` bounds.

## 2. The "Dirty Dozen" Attack Payloads (All Must Return `PERMISSION_DENIED`)
1. **Self-Escalation on Register**: `POST /users/{uid}` with `{ role: "OFFICIAL", ... }` by a citizen.
2. **Shadow Field Injection**: `POST /applications/{id}` adding `isVerified: true`.
3. **Owner Spoofing**: `POST /applications/{id}` with `applicantUserId: "victim-uid"`.
4. **PII Cross-User Read**: `GET /users/victim-uid/private/info` as another citizen.
5. **Unauthorized Ownership Read**: `GET /landRecords/parcel-101/ownership/details` as non-owner citizen.
6. **Unverified Email Write**: `POST /complaints/{id}` with `email_verified: false`.
7. **Timestamp Forgery**: `POST /auditLogs/{id}` with client-supplied past timestamp instead of `request.time`.
8. **ID Poisoning**: `POST /applications/{'a'.repeat(200)}` (fails `isValidId`).
9. **State Shortcutting**: Citizen creating an application with `status: "APPROVED"`.
10. **Terminal State Tampering**: Updating a `REJECTED` complaint as a citizen.
11. **Oversized String Exhaustion**: `POST /complaints/{id}` with a 50,000-character `description`.
12. **Blanket List Scraping**: `LIST /applications` or `LIST /auditLogs` by a citizen without owner filter.
