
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

Run this command from `auth-service`, `job-service`, `application-service`, `recruitement-service`, `api-gateway`, and `eureka-server`.

The basic tests cover auth registration/login rules, job endpoint behavior, application lifecycle rules, recruitment aggregation, gateway JWT/role filtering, and Eureka context startup.

The unit tests mock external service/database dependencies; the Eureka context test starts its Spring context. Maven writes detailed test reports under each module's `target/surefire-reports` directory.

## Gateway load balancing, rate limits, and daily quotas

The Gateway uses Eureka-based `lb://` routes. Spring Cloud LoadBalancer uses round-robin selection from the healthy instances registered in Eureka.

Application Service registers with a port-specific Eureka instance ID, and its responses include the `X-Service-Instance` header so that request distribution can be observed.

When an instance becomes unavailable and Eureka removes it from discovery, the remaining healthy instance can continue receiving requests.

The Gateway enforces two independent Redis-backed controls before forwarding routed requests:

- **Rate limiting:** Token-bucket algorithm with 10 requests per second and a burst capacity of 20.
- **Daily quota:** Atomic Redis counter with expiry at the next UTC midnight.

Daily quotas:

| User type | Daily request limit |
|---|---:|
| JOB_SEEKER / CANDIDATE | 200 |
| RECRUITER | 1,000 |
| ADMIN | 5,000 |
| Public / Other identities | 100 |

Both controls are shared across Gateway instances.

Requests are identified using the SHA-256 digest of the verified JWT subject. Requests without a valid JWT subject use the caller's connection IP.

A public request with a valid optional JWT can use that JWT identity.

CORS preflight `OPTIONS` requests are exempt.

Rate or quota exhaustion returns HTTP `429` with `Retry-After`, a JSON error code, and `X-RateLimit-*` / `X-Quota-*` response headers.

Redis is required. If Redis is unavailable, the Gateway fails closed with HTTP `503`. There is no in-memory fallback.

### Redis and Gateway configuration

Start local Redis from the project root. Docker Desktop or Docker Engine must be running.

```powershell
docker compose up -d redis
docker compose ps redis
```

Redis persistence is enabled by the Compose service.

The Gateway defaults to `localhost:6379`. Configure these environment variables when needed:

- `REDIS_HOST`
- `REDIS_PORT`
- `REDIS_PASSWORD`

Do not expose an unauthenticated Redis port outside local development.

### Gateway limit configuration

Limits can be changed using Gateway environment variables.

| Environment variable | Default | Meaning |
|---|---:|---|
| `GATEWAY_RATE_REPLENISH_RATE` | `10` | Tokens replenished per second per identity |
| `GATEWAY_RATE_BURST_CAPACITY` | `20` | Maximum token bucket size |
| `GATEWAY_QUOTA_DAILY_DEFAULT` | `100` | Public/other identity requests per UTC day |
| `GATEWAY_QUOTA_DAILY_CANDIDATE` | `200` | Candidate requests per UTC day |
| `GATEWAY_QUOTA_DAILY_RECRUITER` | `1000` | Recruiter requests per UTC day |
| `GATEWAY_QUOTA_DAILY_ADMIN` | `5000` | Admin requests per UTC day |

### Demonstrate Application Service load balancing

Run each command in its own PowerShell terminal from the project root.

Start the first Application Service instance:

```powershell
Set-Location .\application-service
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8083"
```

Start the second Application Service instance:

```powershell
Set-Location .\application-service
.\mvnw.cmd spring-boot:run "-Dspring-boot.run.arguments=--server.port=8086"
```

Wait for both instances to appear as `UP` in Eureka:

```text
http://localhost:8761
```

Then send several read-only requests through the Gateway. Use a recruiter/admin token for the pipeline endpoint:

```powershell
$token = "<JWT_FROM_LOGIN>"

1..8 | ForEach-Object {
    curl.exe -sS -D - -o NUL `
      -H "Authorization: Bearer $token" `
      http://localhost:8085/api/applications/pipeline |
      Select-String "HTTP/|X-Service-Instance"
}
```

The `X-Service-Instance` values should show which Application Service instance handled each request.

If an instance is stopped, allow Eureka to remove it and repeat the requests. The remaining registered instance should serve the read-only requests.

### Demonstrate HTTP 429 rate limiting and daily quotas

To make the limits easy to demonstrate, set lower values in the PowerShell terminal where the Gateway will run:

```powershell
$env:GATEWAY_RATE_REPLENISH_RATE = "1"
$env:GATEWAY_RATE_BURST_CAPACITY = "2"
$env:GATEWAY_QUOTA_DAILY_CANDIDATE = "3"

Set-Location .\api-gateway
.\mvnw.cmd spring-boot:run
```

Use an existing candidate JWT:

```powershell
$token = "<CANDIDATE_JWT>"

curl.exe -i `
  -H "Authorization: Bearer $token" `
  http://localhost:8085/api/recruitment/health
```

For rate limiting, send several requests concurrently in Postman using Collection Runner, with 10 iterations and zero delay.

Inspect the HTTP `429` response, `Retry-After`, and `X-RateLimit-Remaining` headers.

For daily quota testing, send the same request four times, waiting at least two seconds between requests so that the rate limiter does not trigger first.

The fourth request should return `429` with `daily_quota_exceeded` and `X-Quota-Remaining: 0`.

The daily quota resets at the next UTC midnight.

## PostgreSQL setup

Install PostgreSQL, then create the database once:

```sql
CREATE DATABASE talentsync;
```

Or, if Docker is installed, run this from the project root:

```powershell
docker compose up -d postgres
```

This creates PostgreSQL with the default settings automatically.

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

JWT tokens are returned by email verification and login. Registration first sends an OTP and does not issue a token.

The signing key is in `auth-service/src/main/resources/application.properties` and should be moved to a secret environment variable for production.

### Email verification (registration)

New job-seeker registrations must verify their email before receiving a JWT.

`POST /api/auth/register` creates an unverified account and sends a six-digit OTP.

Submit `POST /api/auth/verify-email` with:

```json
{
  "email": "candidate@example.com",
  "otp": "123456"
}
```

This verifies the account and returns the JWT.

`POST /api/auth/resend-otp` with:

```json
{
  "email": "candidate@example.com"
}
```

requests another code.

Codes expire after five minutes, allow five failed attempts, and have a 60-second resend cooldown.

Existing database users are treated as verified so this addition does not lock out existing accounts. Recruiter approval remains a separate role workflow.

For local development, OTP delivery defaults to `OTP_DELIVERY_MODE=console`; read the code in the Auth Service terminal.

For SMTP delivery, set `OTP_DELIVERY_MODE=smtp` and configure:

- `SMTP_HOST`
- `SMTP_PORT`
- `SMTP_USERNAME`
- `SMTP_PASSWORD`
- `SMTP_AUTH`
- `SMTP_STARTTLS`
- `OTP_FROM_ADDRESS`

Render Free blocks outbound SMTP ports, so for a free Render deployment use `OTP_DELIVERY_MODE=resend`, set `RESEND_API_KEY`, and set `OTP_FROM_ADDRESS` to a sender allowed by Resend.

The Resend API sends over HTTPS. Resend's test sender `onboarding@resend.dev` can send to the email address associated with your Resend account. Verify a domain to send OTPs to other recipients.

Never commit the API key, and do not use console delivery in a deployed environment because it logs the code.

Render Free services can sleep when idle, and its free Postgres expires after 30 days. Check provider limits before relying on a demo deployment.

## Role-based access

New registrations are always created as approved `JOB_SEEKER` accounts and can log in immediately.

A job seeker can request recruiter access from their profile or with:

```text
PUT /api/auth/recruiter-request
```

An admin can approve or decline requests from `/admin/users`.

No role dropdown is shown during signup.

Approved recruiters and admins can manage jobs at `/recruiter/jobs` and applications at `/recruiter/applications` in the frontend.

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

Send the header:

```text
Authorization: Bearer ADMIN_TOKEN
```

A pending user cannot log in until approval.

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
| API Gateway | 8085 | Routing, CORS, Eureka load balancing, JWT authorization, Redis traffic controls |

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

Gateway routes are defined in `api-gateway/src/main/java/com/klu/api_gateway/GatewayRoutes.java`.

`JwtGatewayFilter.java` validates JWTs and applies role checks.

Eureka resolves each `lb://service-name` route.

Redis-backed traffic controls apply rate limits and daily quotas across Gateway instances.

### 5. PostgreSQL persistence

The Auth, Job, and Application services use Spring Data JPA and PostgreSQL.

Tables are created or updated using:

```properties
spring.jpa.hibernate.ddl-auto=update
```

### Non-backend rubric items

The LinkedIn DTI article/review and MOOC certificate progress are academic deliverables outside the backend code.

Add the article link/review and certificate progress separately to the submission document; they cannot be generated by this project.
