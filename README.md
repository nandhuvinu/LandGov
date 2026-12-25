# LandGov — Integrated GIS-Based Digital Public Infrastructure for Land Governance

This workspace includes:
1. **Interactive Web & Mobile-Responsive Application** (`server.ts` + `src/`): Runs live on port `3000` with Leaflet + OpenStreetMap GeoJSON parcel mapping, Express REST API, JWT authentication, role-based access control, and document upload/download.
2. **Native Android Mobile Application** (`android-app/`): Complete Kotlin + Jetpack Compose + Material 3 + Navigation Compose + MVVM + Retrofit + MapLibre Android SDK (OpenStreetMap + GeoJSON) project ready for Android Studio.
3. **Django REST + PostGIS Backend** (`django-backend/`): PostgreSQL + PostGIS spatial models, GeoJSON serializers, JWT authentication, server-enforced Official RBAC, and Audit Logging.

---

## Important Data & Integration Notice

- Parcel records and GeoJSON boundaries included in the sandbox dataset are **illustrative sample records (non-official)** for demonstration and testing.
- No external government database, municipal tax payment gateway, or SMTP provider is pre-connected.

---

## Running the Interactive Web Prototype

```bash
npm install
npm run dev
```

Visit `http://localhost:3000`.

### First-Run Government Official Access
- No hardcoded passwords or backdoor accounts exist.
- Register a new account in the **Register** tab:
  - Select **Citizen** for standard citizen workflows.
  - Select **Government Official**: If `OFFICIAL_AUTHORIZATION_CODE` is unset in `.env` and no Official exists yet, the first Official registration claims the initial Official seat. Subsequent Official requests remain Citizen accounts with `pendingOfficialRequest: true` until approved by an authorized Official in the Official Portal (or via `OFFICIAL_AUTHORIZATION_CODE`).

---

## Running the Native Android App (`/android-app`)

1. Open `/android-app` in **Android Studio Ladybug** (or newer) with **JDK 17** and Android SDK 35.
2. Optionally create `/android-app/local.properties` and set:
   ```properties
   LANDGOV_BASE_URL=http://10.0.2.2:8000/
   ```
   (Use `http://10.0.2.2:3000/` to point the Android Emulator directly at the Express API in this workspace.)
3. Sync Gradle and run on an Android emulator or physical device (Min SDK 26).

---

## Running the Django REST + PostGIS Backend (`/django-backend`)

1. Copy environment configuration:
   ```bash
   cd django-backend
   cp .env.example .env
   ```
2. Start PostgreSQL/PostGIS and Django API:
   ```bash
   docker compose up --build
   ```
3. Apply spatial database migrations and run unit tests:
   ```bash
   docker compose exec api python manage.py migrate
   docker compose exec api python manage.py test records
   ```
