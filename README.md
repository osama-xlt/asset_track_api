# AssetTrack Backend API (Spring Boot)

Lightweight offline-sync-ready RESTful API for the **AssetTrack Field Audit MVP**, built with Java 21, Spring Boot 4.2, Spring Security OAuth2 Resource Server (JWT), and Spring Data JPA.

Also setup Postgresql with database named assettrackdb

## Seed Credentials

Two inspector accounts are seeded automatically on startup:

| Username | Email | Password | User ID |
|---|---|---|---|
| `inspector1` | `inspector@assettrack.com` | `password123` | `11111111-1111-1111-1111-111111111111` |
| `inspector2` | `inspector2@assettrack.com` | `password123` | `22222222-2222-2222-2222-222222222222` |

All 10 seed assets (`AST-1001` through `AST-1010`) from the specification are also seeded automatically on startup.

## Running the Server

### Option 1: PostgreSQL (Default)
Create a database named `assettrackdb` (or pass custom `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` environment variables):

```powershell
$env:DB_URL="jdbc:postgresql://localhost:5432/assettrackdb"
$env:DB_USERNAME="postgres"
$env:DB_PASSWORD="postgres"
.\gradlew.bat bootRun
```

### Option 2: Zero-Config Local File Relational DB (`local` profile)
Run immediately without external database setup (persists to `./data/assettrackdb`):

```powershell
.\gradlew.bat bootRun --args="--spring.profiles.active=local"
```

### Running Automated Tests
```powershell
.\gradlew.bat test
```

## API Endpoints

### 1. `POST /auth/login` (Public)
Authenticates an inspector by `username` or `email` and returns a Bearer JWT `accessToken`, `refreshToken`, and UTC session expiry metadata.

```bash
curl -X POST http://localhost:8080/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"inspector1","password":"password123"}'
```

*(Optional token renewal)*: `POST /auth/refresh` with `{"refreshToken":"..."}`.

### 2. `GET /assets` (Bearer JWT)
Supports pagination (`page`, `size`, `sortBy`, `sortDir`) and optional delta syncing via `?updatedSince={ISO8601_UTC}`.

```bash
# Paginated fetch
curl "http://localhost:8080/assets?page=0&size=5" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"

# Delta sync since UTC watermark
curl "http://localhost:8080/assets?updatedSince=2026-11-24T11:20:00Z" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```

### 3. `POST /audits` (Bearer JWT — Multipart & Idempotent)
Accepts `multipart/form-data` with client-generated UUID `auditId`, `assetId`, `conditionStatus`, `notes` (optional), `gpsCoords` (`lat,lng`), `clientTimestamp` (ISO-8601 UTC), and `photo` file.

- **Idempotency**: Retrying an already-processed `auditId` (sequentially or concurrently after a dropped mobile connection) avoids creating duplicate database rows or orphan files and returns a clean `200 OK` with `"idempotentReplay": true`.

```bash
curl -X POST http://localhost:8080/audits \
  -H "Authorization: Bearer <ACCESS_TOKEN>" \
  -F "auditId=550e8400-e29b-41d4-a716-446655440000" \
  -F "assetId=AST-1001" \
  -F "conditionStatus=GOOD" \
  -F "notes=Operating normally at 115 PSI" \
  -F "gpsCoords=37.7749,-122.4194" \
  -F "clientTimestamp=2026-11-29T10:15:30Z" \
  -F "photo=@inspection.jpg"
```

### 4. `GET /audits` (Bearer JWT)
Returns submitted audits filtered by `assetId`, `userId`, `username`, or `mine=true` (plus `GET /audits/{auditId}/photo` to view uploaded photo evidence).

```bash
curl "http://localhost:8080/audits?assetId=AST-1001" \
  -H "Authorization: Bearer <ACCESS_TOKEN>"
```
