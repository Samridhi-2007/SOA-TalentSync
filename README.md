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

## Demonstrate Gateway load balancing locally

The API Gateway routes job requests to `lb://job-service`; Eureka supplies registered instances and Spring Cloud LoadBalancer distributes requests among the available instances. To see which instance handled a request, start Eureka, PostgreSQL, and the API Gateway, then run Job Service twice from two separate PowerShell terminals:

```powershell
# Terminal 1, from job-service
$env:PORT = "8082"
.\mvnw.cmd spring-boot:run
```

```powershell
# Terminal 2, from job-service
$env:PORT = "8086"
.\mvnw.cmd spring-boot:run
```

Wait until both `job-service` instances appear in Eureka, then send several requests through the Gateway:

```text
GET http://localhost:8085/api/jobs/instance
```

The JSON response includes `instanceId`, which should alternate between `job-service:8082` and `job-service:8086` as Spring Cloud LoadBalancer distributes requests. Send each request separately; browser caching or a Postman collection runner setting could otherwise obscure the result. This endpoint is for demonstration and identifies the instance that answered the request.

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

For local development, OTP delivery defaults to `OTP_DELIVERY_MODE=console`; read the code in the Auth Service terminal. For SMTP delivery, set `OTP_DELIVERY_MODE=smtp` and configure `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `SMTP_AUTH`, `SMTP_STARTTLS`, and `OTP_FROM_ADDRESS`. Render Free blocks outbound SMTP ports, so for a free Render deployment use `OTP_DELIVERY_MODE=resend`, set `RESEND_API_KEY`, and set `OTP_FROM_ADDRESS` to a sender allowed by Resend. The Resend API sends over HTTPS. Resend's test sender `onboarding@resend.dev` can send to the email address associated with your Resend account; verify a domain to send OTPs to other recipients. Never commit the API key, and do not use console delivery in a deployed environment because it logs the code. Render Free services can sleep when idle, and its free Postgres expires after 30 days; check the provider limits before relying on a demo deployment.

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
