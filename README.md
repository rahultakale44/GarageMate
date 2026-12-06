# GarageMate

Hyperlocal roadside assistance and garage discovery platform. Vehicle owners in distress can find nearby verified garages, request emergency help, track the assigned mechanic in real time, receive a digital quotation, and pay securely — all from one web application.

## Technology stack

| Layer | Technology |
|---|---|
| Frontend | React 18 + TypeScript, Vite, Tailwind CSS |
| Backend | Java 21, Spring Boot 3.3, Maven |
| Database | MySQL 8 |
| Security | Spring Security, JWT (access + refresh tokens), BCrypt |
| Real-time | WebSocket / STOMP over SockJS |
| Payments | Razorpay (booking fee + final service payment) |
| Image storage | Cloudinary |
| Email | Spring Mail (SMTP) |
| Maps | Leaflet + OpenStreetMap, Nominatim geocoding |
| API docs | Swagger UI / OpenAPI 3 (`/swagger-ui/index.html`) |
| Containers | Docker + Docker Compose |

## Repository structure

```
GarageMate/
├── frontend/          # React + TypeScript SPA (Vite)
├── backend/           # Spring Boot API (Java 21, Maven)
│   ├── src/main/      # Application source
│   ├── src/test/      # 659 unit + integration tests
│   └── pom.xml
├── images/            # Sample garage images for seeding
├── docker-compose.yml # Full-stack local/production orchestration
├── .env.example       # Environment variable reference (no secrets)
└── README.md
```

## User roles

| Role | Description |
|---|---|
| `USER` | Vehicle owner — requests assistance, pays, reviews |
| `GARAGE_OWNER` | Garage operator — receives requests, assigns mechanics, creates quotations |
| `ADMIN` | Platform administrator — verifies garages, manages users, handles complaints |

## Core workflows

1. User registers, adds a vehicle, pays the booking fee.
2. Nearby garages receive a real-time notification and submit offers.
3. User accepts an offer; the garage assigns a mechanic.
4. Mechanic travels to the user (live location visible on map).
5. Garage sends a digital quotation; user approves it.
6. Mechanic completes the job; user verifies with an OTP.
7. User pays the final service amount and submits a review.

## Running locally

### Prerequisites

- Java 21 (`JAVA_HOME` pointing to JDK 21)
- Maven 3.9+ (or use `./mvnw` / `mvnw.cmd` in `backend/`)
- Node.js 20+
- MySQL 8 running locally (or use Docker Compose)

### Backend

```bash
cd backend

# Copy and configure the local profile (never commit this file)
cp src/main/resources/application-local.yml.example \
   src/main/resources/application-local.yml
# Edit application-local.yml: set DB_PASSWORD and optionally SMTP/Cloudinary/Razorpay

# Set required environment variables
$env:DB_NAME     = "garagemate"
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = "your_password"
$env:JWT_ACCESS_SECRET  = "local-access-secret-at-least-32-chars"
$env:JWT_REFRESH_SECRET = "local-refresh-secret-at-least-32-chars"

# Run with local profile
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Backend starts on `http://localhost:5000`.
Swagger UI: `http://localhost:5000/swagger-ui/index.html`

### Frontend

```bash
cd frontend

# Copy and configure
cp .env.example .env
# Edit .env — set VITE_RAZORPAY_KEY_ID to your test key

npm install
npm run dev
```

Frontend starts on `http://localhost:5173`.

The Vite dev server proxies `/api` to `http://localhost:5000` automatically.

### Running tests

```bash
cd backend
./mvnw clean test
# 659 tests, 0 failures
```

## Docker Compose (full stack)

```bash
# Copy and configure
cp .env.example .env
# Edit .env — fill in DB passwords, JWT secrets, Razorpay/Cloudinary/SMTP credentials

docker compose up --build
```

| Service | Exposed port | Description |
|---|---|---|
| `frontend` | 80 | Nginx serving the React SPA; proxies `/api` and `/ws` to backend |
| `backend` | internal only | Spring Boot API |
| `db` | internal only | MySQL 8 |

Access the application at `http://localhost`.
API docs at `http://localhost/api` (Nginx proxies to Spring Boot Swagger UI).

## Environment variables

See `.env.example` for the full list with descriptions.
Key variables:

| Variable | Used by | Description |
|---|---|---|
| `DB_PASSWORD` | backend, db | MySQL password |
| `JWT_ACCESS_SECRET` | backend | HS256 signing key (min 32 chars) |
| `JWT_REFRESH_SECRET` | backend | Refresh token signing key |
| `RAZORPAY_KEY_ID` / `_KEY_SECRET` | backend | Razorpay API credentials |
| `RAZORPAY_WEBHOOK_SECRET` | backend | Webhook HMAC verification |
| `CLOUDINARY_*` | backend | Image upload credentials |
| `SMTP_HOST` / `SMTP_USER` / `SMTP_PASSWORD` | backend | Transactional email |
| `VITE_API_BASE_URL` | frontend build | Backend API base URL (baked at build time) |
| `VITE_RAZORPAY_KEY_ID` | frontend build | Public Razorpay key (baked at build time) |

## Security

- All endpoints except public auth, garage discovery, and Razorpay webhook require a valid JWT.
- Passwords are hashed with BCrypt (strength 10).
- Refresh tokens are single-use and stored hashed; revocation is enforced server-side.
- WebSocket connections require a valid JWT in the STOMP `CONNECT` frame.
- Role-based access is enforced with `@PreAuthorize` at the method level.
- Razorpay webhook payloads are verified with HMAC-SHA256 before processing.

## Deployment

This application can be deployed to any platform that supports Docker containers and a managed MySQL database.

Recommended setup:
- **Frontend**: Static build uploaded to a CDN (Vercel, Netlify, CloudFront), or served via the Docker Nginx image.
- **Backend**: Any container host (Railway, Render, Fly.io, AWS ECS, GCP Cloud Run).
- **Database**: Managed MySQL service (PlanetScale, Railway, AWS RDS, Aiven).

Deployment checklist:
1. Provision a managed MySQL 8 database.
2. Set all environment variables from `.env.example` in the hosting platform.
3. Set `SPRING_PROFILES_ACTIVE=prod` on the backend.
4. Set `FRONTEND_URL` to the public URL of the deployed frontend (for CORS).
5. Configure the Razorpay webhook URL to `https://your-backend-url/api/payments/webhook`.
6. Build and deploy the backend image using `backend/Dockerfile`.
7. Build and deploy the frontend image using `frontend/Dockerfile` with correct `VITE_*` build args.
8. Verify: `GET /actuator/health` returns `{"status":"UP"}`.

## License

Private — all rights reserved.
