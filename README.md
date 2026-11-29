# TalentSync

Simple microservices project for job posting and recruitment tracking.

## Services

1. Eureka Server - `8761`
2. Auth Service - `8081`
3. Job Service - `8082`
4. Application Service - `8083`
5. Recruitment Service - `8084` (pipeline aggregation)
6. API Gateway - `8085`

User, job, and application data is stored in PostgreSQL. The default connection is `localhost:5432`, database `talentsync`, username `postgres`, password `postgres`. You can change it with `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` environment variables.

## Run

Open one terminal in each service folder and run:

```text
mvn spring-boot:run
```

Start Eureka first, then the other services, and finally the frontend:

```text
cd frontend
npm run dev
```

Open the URL shown by Vite. The frontend calls the API Gateway on port `8085`.

## Run backend tests

Each backend module has its own Maven test suite. From a service folder, run:

```powershell
.\mvnw.cmd test
```

Run this command from `auth-service`, `job-service`, `application-service`, `recruitement-service`, `api-gateway`, and `eureka-server`. The basic tests cover auth registration/login rules, job endpoint behavior, application lifecycle rules, recruitment aggregation, gateway JWT/role filtering, and Eureka context startup. The unit tests mock external service/database dependencies; the Eureka context test starts its Spring context. Maven writes detailed test reports under each module's `target/surefire-reports` directory.

## Gateway load balancing, rate limits, and daily quotas

The Gateway keeps its Eureka `lb://` routes. Spring Cloud LoadBalancer uses round-robin selection from the healthy instances in Eureka; Application Service registers a port-specific instance ID, and its responses include `X-Service-Instance` so distribution can be observed. Once Eureka removes an unavailable instance, the remaining instance continues receiving requests; an empty registry produces the Gateway's normal service-unavailable response.

The Gateway enforces two independent Redis-backed controls before forwarding a routed request:

- A token-bucket rate limit: 10 requests/second with a burst of 20, keyed by the SHA-256 digest of the verified JWT subject. Requests without a valid JWT subject (including anonymous/public calls) use the caller's connection IP.
- A daily quota, counted atomically in Redis and expiring at the next UTC midnight: 200 requests for `JOB_SEEKER`/`CANDIDATE`, 1,000 for `RECRUITER`, 5,000 for `ADMIN`, and 100 for public/other identities.

Both controls are shared across Gateway instances. A public request with a valid optional JWT is keyed by that JWT identity; requests without a valid JWT subject (including anonymous/public calls) use the default quota/IP policy. CORS preflight `OPTIONS` requests are exempt. Rate and quota exhaustion return HTTP 429 with `Retry-After`, a JSON error code, and `X-RateLimit-*` / `X-Quota-*` headers. Redis is required: the Gateway fails closed with HTTP 503 if Redis is unavailable; there is no in-memory fallback.

### Redis and Gateway configuration

Start local Redis from the project root (Docker Desktop/Engine must be running):

```powershell
docker compose up -d redis
docker compose ps redis
```

Redis persistence is enabled by the Compose service. The Gateway defaults to `localhost:6379`; set `REDIS_HOST`, `REDIS_PORT`, and (when Redis requires authentication) `REDIS_PASSWORD` in its environment to override the connection. Do not expose an unauthenticated Redis port outside local development.

Limits can be changed through Gateway environment variables:

| Environment variable | Default | Meaning |
|---|---:|---|
| `GATEWAY_RATE_REPLENISH_RATE` | `10` | Tokens replenished per second per identity |
| `GATEWAY_RATE_BURST_CAPACITY` | `20` | Maximum token bucket size |
| `GATEWAY_QUOTA_DAILY_DEFAULT` | `100` | Public/other identity requests per UTC day |
| `GATEWAY_QUOTA_DAILY_CANDIDATE` | `200` | Candidate requests per UTC day |
| `GATEWAY_QUOTA_DAILY_RECRUITER` | `1000` | Recruiter requests per UTC day |
| `GATEWAY_QUOTA_DAILY_ADMIN` | `5000` | Admin requests per UTC day |

### Run two Application Service instances

Run each command in its own PowerShell terminal from the project root. Both instances use the existing environment configuration and register independently with Eureka:

```powershell
Set-Location .\application-service
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8083"
```

```powershell
Set-Location .\application-service
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8086"
```

Wait for both instances to appear as `UP` in Eureka at `http://localhost:8761`, then send several read-only requests through the Gateway. Use a recruiter/admin token for the pipeline endpoint:

```powershell
$token = "<JWT_FROM_LOGIN>"
1..8 | ForEach-Object {
  curl.exe -sS -D - -o NUL -H "Authorization: Bearer $token" `
    http://localhost:8085/api/applications/pipeline |
    Select-String "HTTP/|X-Service-Instance"
}
```

The `X-Service-Instance` values should alternate between the two Application Service ports. If an instance is stopped, allow Eureka to remove it and repeat; the remaining registered instance should serve the read-only request.

### Demonstrate HTTP 429

To make the limits easy to demonstrate, set low values in the PowerShell terminal where the Gateway will run, then start the Gateway from `api-gateway`:

```powershell
$env:GATEWAY_RATE_REPLENISH_RATE = "1"
$env:GATEWAY_RATE_BURST_CAPACITY = "2"
$env:GATEWAY_QUOTA_DAILY_CANDIDATE = "3"
Set-Location .\api-gateway
.\mvnw.cmd spring-boot:run
```

Use an existing candidate JWT (no user or application records are created):

```powershell
$token = "<CANDIDATE_JWT>"
curl.exe -i -H "Authorization: Bearer $token" http://localhost:8085/api/recruitment/health
```

For rate limiting, run that request several times concurrently in Postman (Collection Runner, 10 iterations, zero delay) and inspect the HTTP 429 response, `Retry-After`, and `X-RateLimit-Remaining`. For the daily quota, issue the same request four times, waiting at least two seconds between requests so the rate limiter does not trigger first; the fourth request should return 429 with `daily_quota_exceeded` and `X-Quota-Remaining: 0`. The quota resets at the next UTC midnight.

## PostgreSQL setup

Install PostgreSQL, then create the database once:

```sql
CREATE DATABASE talentsync;
```

Or, if Docker is installed, run `docker compose up -d postgres` from the project root. This creates PostgreSQL with the default settings automatically.

Start PostgreSQL before starting the Auth, Job, and Application services. Spring Boot creates the tables automatically on first run.

If RBAC was added after an older database already existed, run once in pgAdmin:

```sql
ALTER TABLE users ADD COLUMN IF NOT EXISTS approved BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE users ADD COLUMN IF NOT EXISTS recruiter_requested BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE users SET role = 'JOB_SEEKER', approved = TRUE WHERE role = 'CANDIDATE';
```

## Main API examples

```text
POST /api/auth/register
POST /api/auth/verify-email
POST /api/auth/resend-otp
POST /api/auth/login
GET  /api/jobs
POST /api/jobs
PUT  /api/jobs/{id}
DELETE /api/jobs/{id}
GET  /api/applications
POST /api/applications
PUT  /api/applications/{id}/status?value=INTERVIEW
PUT  /api/applications/{id}/interview?value=2026-11-01T10:30:00
GET  /api/candidates/{email}/resume
GET  /api/recruitment/pipeline
```

JWT tokens are returned by email verification and login. Registration first sends an OTP and does not issue a token. The signing key is in `auth-service/src/main/resources/application.properties` and should be moved to a secret environment variable for production.

### Email verification (registration)

New job-seeker registrations must verify their email before receiving a JWT. `POST /api/auth/register` creates an unverified account and sends a six-digit OTP. Submit `POST /api/auth/verify-email` with `{"email":"candidate@example.com","otp":"123456"}` to verify the account and receive the JWT. `POST /api/auth/resend-otp` with `{"email":"candidate@example.com"}` requests another code. Codes expire after five minutes, allow five failed attempts, and have a 60-second resend cooldown. Existing database users are treated as verified so this addition does not lock out existing accounts; recruiter approval remains a separate role workflow.

For local development, OTP delivery defaults to `OTP_DELIVERY_MODE=console`; read the code in the Auth Service terminal. For real email delivery set `OTP_DELIVERY_MODE=smtp` and configure `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS`, and `OTP_FROM_ADDRESS` in the environment. Do not use console delivery in a deployed environment because it logs the code.

## Role-based access

New registrations are always created as approved `JOB_SEEKER` accounts and can log in immediately. A job seeker can request recruiter access from their profile or with `PUT /api/auth/recruiter-request`; an admin can approve or decline requests from `/admin/users`. No role dropdown is shown during signup. Approved recruiters and admins can manage jobs at `/recruiter/jobs` and applications at `/recruiter/applications` in the frontend.

Default admin login:

```text
Email: admin@talentsync.com
Password: admin123
```

Use the admin token with:

```text
GET /api/admin/users
PUT /api/admin/users/{email}/approve?role=JOB_SEEKER
PUT /api/admin/users/{email}/approve?role=RECRUITER
```

Send the header `Authorization: Bearer ADMIN_TOKEN`. A pending user cannot log in until approval.

## Backend evaluation checklist

### 1. Problem analysis and requirements

TalentSync supports corporate job posting, candidate applications, application status tracking, recruiter approval, and admin-controlled access.

### 2. Microservices and discovery

| Service | Port | Responsibility |
|---|---:|---|
| Eureka Server | 8761 | Service registration and discovery |
| Auth Service | 8081 | Users, BCrypt passwords, JWT, RBAC, admin approval |
| Job Service | 8082 | PostgreSQL job CRUD |
| Application Service | 8083 | PostgreSQL applications and pipeline counts |
| Recruitment Service | 8084 | Recruitment health and pipeline aggregation through Application Service |
| API Gateway | 8085 | Routing, CORS, Eureka load balancing, JWT authorization |

### 3. JWT and RBAC

Auth Service creates signed JWT tokens. The Gateway validates the token before forwarding protected requests.

| Request | Required role |
|---|---|
| Register/login/jobs list/pipeline | Public |
| Create/update/delete job | RECRUITER or ADMIN |
| Submit application | JOB_SEEKER |
| List applications, change application status, schedule interviews, view applicant resumes | RECRUITER or ADMIN |
| Admin user approval | ADMIN |
| Request recruiter access | JOB_SEEKER |

Invalid or missing tokens return `401`. Valid tokens with the wrong role return `403`.

### 4. API Gateway

Gateway routes are defined in `api-gateway/src/main/java/com/klu/api_gateway/GatewayRoutes.java`. `JwtGatewayFilter.java` validates JWTs and applies role checks. Eureka resolves each `lb://service-name` route.

### 5. PostgreSQL persistence

The Auth, Job, and Application services use Spring Data JPA and PostgreSQL. Tables are created or updated using `spring.jpa.hibernate.ddl-auto=update`.

### Non-backend rubric items

The LinkedIn DTI article/review and MOOC certificate progress are academic deliverables outside the backend code. Add the article link/review and certificate progress separately to the submission document; they cannot be generated by this project.
