# TalentSync: project walkthrough and rubric review

This document describes the implementation visible in this repository and compares it with the five rows in the supplied **Review 1 – Architecture, Design & Initial Implementation** rubric. The rubric is evaluation criteria, not project instructions. The score estimates below are a code review, not an official grade; runtime behavior, instructor expectations, and evidence presented during evaluation can change the result.

## 1. What the project does

TalentSync is a job recruitment application. Job seekers can register, sign in, browse jobs, apply, track their applications, update a profile, and upload a resume. Recruiters can manage jobs, review applications, change application statuses, arrange interviews, and review candidate resumes. An admin can review accounts and grant recruiter access. The React frontend sends HTTP requests through a Spring Cloud Gateway; backend services use Spring Boot, PostgreSQL, Spring Data JPA, JWT, Eureka, and Feign.

## 2. Architecture and request path

```text
React / Vite (5173)
        |
        | HTTP /api/... + optional Authorization: Bearer <JWT>
        v
API Gateway (8085) -- validates JWT and checks some role/method/path rules
        |
        | lb://service-name, resolved through Eureka
        +--> Auth Service (8081) --------> PostgreSQL: users, profile, resume
        +--> Job Service (8082) --------> PostgreSQL: jobs
        +--> Application Service (8083) -> PostgreSQL: applications
        +--> Recruitment Service (8084) -> Feign call -> Application Service

Eureka Server (8761) is the service registry used by the clients and gateway.
```

1. Start PostgreSQL and Eureka, then start the services and the frontend. The README gives the local commands. The Docker Compose file starts **PostgreSQL only**; it does not start the Java services, Eureka, or frontend.
2. Each Eureka client registers under its `spring.application.name`. Gateway routes use `lb://...` names so the gateway resolves service instances through discovery rather than hard-coding backend ports.
3. Auth Service creates and signs a JWT after registration or login. The gateway checks its signature/expiry and applies route rules to many requests. Candidate and application controllers also perform some JWT checks themselves.
4. The selected service processes the request; JPA repositories read or write that service's tables in the shared PostgreSQL database.
5. Recruitment Service aggregates application counts by calling Application Service with OpenFeign.

The repository has separate services and service discovery, but it is not fully isolated from a security perspective: backend ports are independently exposed, and the Auth Service Spring Security chain permits all requests. See the security rubric section.

## 3. Services and responsibilities

| Component | Port | Responsibility and implementation |
|---|---:|---|
| Eureka Server | 8761 | Registry only. It disables registering itself and fetching a registry. |
| Auth Service | 8081 | Registration/login, BCrypt password hashes, JWT issue/parse, role and admin approval, candidate profile and resume storage. |
| Job Service | 8082 | Job CRUD using a JPA entity and repository. Public listing/detail; gateway intends to restrict writes to recruiters/admins. |
| Application Service | 8083 | Submit applications, prevent repeat applications (application-level check), validate status changes, schedule interview time, query candidate/recruiter applications, count statuses. Calls Job Service to verify a job and get its current title. |
| Recruitment Service | 8084 | Health response and pipeline-count aggregation through a Feign client to Application Service. |
| API Gateway | 8085 | Routes `/api/...` to services, performs JWT validation/role checks for configured request patterns, and configures CORS. |
| React frontend | 5173 (Vite default) | Candidate, recruiter, and admin pages; stores token/role in browser local storage and calls the gateway. |
| PostgreSQL | 5432 | Persistent store. Auth, Job, and Application services each own their JPA entities/repositories, but the current configuration points them at the same database. |

## 4. API catalogue

All public browser calls use `http://localhost:8085`. Unless stated otherwise, protected calls send `Authorization: Bearer <token>`. The backend path and gateway path are the same.

### Authentication and admin — Auth Service

| Method and path | Intended access | Function |
|---|---|---|
| `POST /api/auth/register` | Public | Creates a `JOB_SEEKER` account and returns a token plus user details. Password is BCrypt encoded. Duplicate email is reported as a bad request. |
| `POST /api/auth/login` | Public | Checks email/password and approval state; returns a new token and user details, or an authentication error. |
| `GET /api/auth/health` | Public | Auth-service liveness text. |
| `PUT /api/auth/recruiter-request` | Job seeker | Marks the logged-in account as requesting recruiter access. |
| `GET /api/admin/users` | Admin | Lists user name, email, role, approval, and recruiter-request state. |
| `PUT /api/admin/users/{email}/approve?role=JOB_SEEKER` | Admin | Approves an account as a job seeker. |
| `PUT /api/admin/users/{email}/approve?role=RECRUITER` | Admin; requires a recruiter request | Grants recruiter role and clears the request flag. |

The admin account is seeded on Auth Service startup if absent: `admin@talentsync.com` / `admin123`. These are development credentials and must be replaced for a real deployment.

### Candidate profile and resume — Auth Service

| Method and path | Intended access | Function |
|---|---|---|
| `GET /api/candidates/{email}` | Candidate, own email | Reads profile fields. |
| `PUT /api/candidates/{email}` | Candidate, own email | Updates name, phone, skills, and location. |
| `POST /api/candidates/{email}/resume` | Candidate, own email | Uploads multipart field `file`; stores bytes, original filename, and content type in the user record. |
| `GET /api/candidates/{email}/resume` | Candidate themself, recruiter, or admin | Downloads resume bytes with attachment headers. |

The controller checks token identity/role. Resume upload checks that a file exists, but the implementation shown does not enforce file type or an explicit size limit.

### Jobs — Job Service

| Method and path | Intended access | Function |
|---|---|---|
| `GET /api/jobs` | Public | Lists all jobs. |
| `GET /api/jobs/{id}` | Public | Reads one job; missing job maps to 404. Also called internally by Application Service. |
| `POST /api/jobs` | Recruiter/admin through gateway | Creates a job. Requires title, department, description; status is `OPEN` or `CLOSED`; returns 201. |
| `PUT /api/jobs/{id}` | Recruiter/admin through gateway | Partially updates supplied fields and returns the saved job; missing job maps to 404. |
| `DELETE /api/jobs/{id}` | Recruiter/admin through gateway | Deletes a job and returns 204; missing job maps to 404. |

### Applications — Application Service

| Method and path | Intended access | Function |
|---|---|---|
| `POST /api/applications` | Job seeker | Creates an application. The service verifies the job by Feign call, copies its title, forces status to `APPLIED`, and rejects a repeat application for the same candidate/job. Success returns 201; duplicate returns 409; missing job returns 404. |
| `GET /api/applications/candidate/{email}` | Candidate, own email | Lists the candidate's applications newest first. |
| `GET /api/applications` | Recruiter/admin | Lists all applications. |
| `PUT /api/applications/{id}/status?value=...` | Recruiter/admin | Sets status to `APPLIED`, `SHORTLISTED`, `INTERVIEW`, `HIRED`, or `REJECTED`; invalid value is a 400 and unknown application a 404. |
| `PUT /api/applications/{id}/interview?value=2026-11-01T10:30:00` | Recruiter/admin | Sets a `LocalDateTime` interview time. Invalid date binding is handled by Spring; missing application returns 404. |

### Recruitment aggregation

| Method and path | Intended access | Function |
|---|---|---|
| `GET /api/recruitment/health` | Requires a valid token under current gateway rules | Returns service/status JSON. |
| `GET /api/recruitment/pipeline` | Public according to gateway filter | Returns totals for `applied`, `shortlisted`, `interview`, and `hired`. Recruitment Service calls Application Service, which counts stored statuses. `REJECTED` is a valid application status but is not included in this summary. |

Application Service also defines `GET /api/recruitment/pipeline` directly. The gateway routes the public path to Recruitment Service, which in turn calls the application-service endpoint. The duplicate-looking endpoint is therefore an internal aggregation target, not the public gateway route.

## 5. Typical end-to-end flows

### Job seeker applies

1. Register or log in; Auth Service returns a signed JWT containing email as subject and role as a claim.
2. Browse jobs through `GET /api/jobs`.
3. Submit job ID and candidate email through `POST /api/applications` with the token.
4. Gateway checks the token and expected role. Application Service independently checks that the token email matches the submitted candidate email.
5. Application Service calls Job Service through Eureka/Feign, verifies the job, copies the canonical title, checks for an existing application, then stores it with status `APPLIED`.
6. The candidate lists their own applications using the email-scoped endpoint.

### Recruiter reviews a candidate

1. A job seeker submits a recruiter request; an admin approves it with the recruiter role.
2. The recruiter creates/updates/deletes jobs through gateway-protected routes.
3. The recruiter lists applications, sets status, or schedules an interview.
4. The recruiter can download an applicant resume through the candidate resume endpoint.

### Pipeline dashboard

The frontend requests the public recruitment pipeline endpoint. Recruitment Service calls Application Service using the discovered service name, gets grouped counts, then returns them to the frontend.

## 6. Data model and implementation notes

- `User` stores account credentials/role/approval plus profile fields and resume metadata/bytes.
- `Job` stores title, department, description, and open/closed status.
- `Application` stores job ID/title, candidate email, status, submission time, and optional interview time.
- Job and application link by numeric ID rather than a JPA relationship because they are separate services. There is no cross-service database foreign key visible in the code.
- `spring.jpa.hibernate.ddl-auto=update` lets Hibernate adjust schema during startup. This is convenient in development but does not replace versioned database migrations for production.
- Frontend role checks and local storage help drive the UI; they are not a security boundary. Backend/gateway authorization must be authoritative.
- There are test source files, but the visible tests are Spring context-load smoke tests, not endpoint/security/validation/integration coverage. No tests were run as part of this walkthrough.

## 7. Rubric comparison (estimated from checked-in code)

The image presents five criteria, each graded at 2/4/6/8/10 marks. The following estimates assume the evaluator scores the repository implementation as currently checked in.

| Rubric row | Evidence in this project | Estimated band | What keeps it from the top band |
|---|---|---:|---|
| **1. Microservices Design and Service Discovery** | Separate Eureka server; Auth, Job, Application, Recruitment and Gateway apps; named service registrations; `lb://` routes; Feign calls from Application to Job and Recruitment to Application. | **8/10** | Basic decomposition/discovery is real. Reliability/error handling is thin: no circuit breaker/fallback/retry policy is apparent; database remains one shared PostgreSQL instance; service health/operations are minimal; the service called Recruitment mostly forwards a count aggregation. Validate behavior with all services running. |
| **2. REST API Development and HTTP Methods** | GET/POST/PUT/DELETE jobs; GET/POST/PUT applications; profile and admin operations; appropriate 201/204/400/401/403/404/409 responses in several paths; status and required-field checks. | **8/10** | There is no consistent validation framework use (`@Valid`/constraints are not apparent on request DTOs/controllers), no standardized error body, and broad exception paths can produce inconsistent responses. Applications use ad-hoc request validation, no application DELETE, and interviews use query parameters for a date/time. The rubric's top band expects complete resource handling, validation, status codes, standardized responses. |
| **3. Security Implementation** | Signed/expiring JWTs, BCrypt password hashes, role checks at gateway, additional identity checks in candidate/application controllers, admin approval flow, CORS configuration. | **6/10** | Most important gap: Auth Service's `SecurityConfig` says `anyRequest().permitAll()`, and Job Service has no controller-level authorization, so direct access to service ports can bypass gateway restrictions. JWT secret is hardcoded and shared across services; default admin credentials are predictable; registration lacks DTO constraint validation; gateway role/path rules are manually maintained. These gaps prevent calling this secure, reliable end-to-end JWT authorization. |
| **4. Database Integration and CRUD Operations** | PostgreSQL configured for Auth, Job, Application; JPA entities/repositories; CRUD on jobs; application create/read/update and count queries; user/profile/resume persistence. | **8/10** | The rubric's top band asks for efficient integration, relationships, query methods, transaction management. Query methods exist, but transactions are sparse, application duplicate prevention is not backed by a database unique constraint and can race, there is no JPA relationship across service boundaries, schema is updated automatically rather than migrated, and resume bytes are stored in the user table. |
| **5. Team Coordination and Code Management** | Git history shows commits from at least two named author identities and a merged pull request, as well as several commits from the primary author. | **6/10 (provisional)** | The repository alone cannot demonstrate clearly assigned work, regular participation by every member, conflict resolution, branch management quality, or meaningful individual contributions. The visible history has limited distinct contributions; get the actual collaboration evidence from all team members/branches/PRs before claiming an 8 or 10. |

**Indicative total: 36/50**, with a reasonable uncertainty range of roughly **32–40/50** because the assessor may weigh team evidence and runtime demonstration differently. This is an estimate, not a guaranteed grade.

## 8. Gaps to address, in priority order

### Priority 1 — enforce security even when a service is called directly

1. Configure backend authorization consistently, especially Job Service, and replace `permitAll()` with explicit authentication/authorization rules. Restrict service ports at the network layer if only the gateway should be public.
2. Move JWT secrets and DB passwords to environment/config secrets; avoid committing a reusable signing key. Replace the seeded default admin password with secure initialization/rotation.
3. Make access decisions using a validated token principal, and test every role/method/path combination. Check recruiter approval/role changes against already-issued tokens, which retain the role claim until they expire.

### Priority 2 — complete validation and predictable REST errors

1. Add bean validation constraints to registration, login, profile, job, and application request DTOs; use `@Valid` and consistent field-level error responses.
2. Add centralized exception handling so missing resources, invalid input, duplicate requests, and unavailable downstream services have stable JSON response shapes.
3. Add tests for success and failure status codes, role restrictions, candidate ownership, duplicate applications, invalid status, and downstream service failures.

### Priority 3 — persistence and service resilience

1. Enforce one application per `(candidate, job_id)` with a database unique constraint and transaction handling, not only an in-memory `synchronized` method check.
2. Add versioned migrations and review entity constraints/indexes. Decide whether resumes belong in object storage rather than database row blobs for the intended scale.
3. Add explicit timeouts and a clear fallback/error response for Feign calls. Consider circuit breaking and health/readiness checks.

### Priority 4 — demonstrate the team criterion

Keep a clear task/ownership record and submit verifiable commit, branch, and merged-PR evidence for each member. Do not infer equal participation from a shared repository or a single merge.

## 9. Short presentation summary

“TalentSync is a Spring Boot microservices recruitment platform with a React frontend. The gateway is the browser entry point and routes requests to services discovered in Eureka. Auth Service manages users, BCrypt passwords, JWTs and role approval; Job Service manages job posts; Application Service handles applications and interviews and verifies job IDs using Feign; Recruitment Service aggregates pipeline counts. PostgreSQL persists account, job, and application data. The project demonstrates service discovery, REST endpoints, JWT/RBAC, and JPA CRUD. The main improvements still needed are enforcing authorization on direct service access, moving secrets/default credentials out of code, using consistent request validation and error responses, adding behavioral tests, and supplying clear per-member collaboration evidence.”

