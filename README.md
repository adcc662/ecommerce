# E-Commerce REST API

A comprehensive e-commerce REST API built with Spring Boot 4.1, featuring JWT authentication, Redis caching, and a fully normalized PostgreSQL database.

## Features

- **JWT Authentication** - Secure token-based authentication with 24-hour expiration
- **Redis Caching** - Automatic caching for product queries with 10-minute TTL
- **Pagination Support** - Configurable pagination for all product listings
- **PATCH Endpoints** - Partial updates for products and order status
- **Flyway Migrations** - Version-controlled database schema management
- **Login rate limiting** - Failed logins limited per email and IP, per email, and per IP
- **Accounts** - Email verification, registration limit per IP, profile and password change
- **Checkout** - Retries that never order twice, limits on unpaid orders, and refunds through a payment provider
- **Order administration** - Orders and payments by status, with customer and address
- **Favorites and reviews** - Per customer, with verified purchases
- **API docs** - OpenAPI description and Swagger UI in the `dev` profile
- **Soft delete** - Deleting a product keeps order history
- **Docker Compose** - Easy setup for PostgreSQL and Redis
- **3NF Database** - 13 normalized tables with optimized indexes

## Tech Stack

- **Java 25** (LTS)
- **Spring Boot 4.1.4**
- **PostgreSQL** - Primary database
- **Redis** - Caching layer
- **Flyway** - Database migrations
- **JWT** - Authentication
- **Lombok** - Boilerplate reduction
- **Gradle 9.8** - Build tool (wrapper included)

## Quick Start

### Prerequisites

- Java 25 (Gradle downloads it automatically via the toolchain resolver if missing)
- Docker and Docker Compose
- Gradle (or use included wrapper)

### 1. Configure the environment

```bash
cp .env.example .env   # then fill in POSTGRES_USER, POSTGRES_PASSWORD and JWT_SECRET
```

### 2. Run the Application

```bash
./gradlew bootRun
```

`bootRun` starts PostgreSQL and Redis from `compose.yaml` automatically and uses the `dev` profile,
which provides a dev-only JWT secret so you do not need to export `JWT_SECRET` locally.
The API is available at `http://localhost:8080`, and its docs at `http://localhost:8080/swagger-ui.html`.

To create an admin on first start, set `ADMIN_EMAIL` and `ADMIN_PASSWORD` (12+ characters).
An existing account with that email is never promoted.

### 3. Run as a container

```bash
docker compose --profile app up -d --build
```

This builds the image and runs the app with PostgreSQL and Redis. The container uses the default
(production) profile, so `JWT_SECRET` must be set in `.env`; it refuses to start without it.
Health: `GET /actuator/health/readiness` (also used by the Docker `HEALTHCHECK`).

## Project Structure

```
src/main/java/com/example/ecommerce/
├── bootstrap/           # Initial admin account
├── config/              # Configuration classes (Security, Redis, limits, API docs)
├── controller/          # REST controllers
├── exception/           # Custom exceptions and global handler
├── models/
│   ├── dto/            # DTOs for request/response
│   ├── entity/         # JPA entities
│   └── enums/          # Enums (OrderStatus, PaymentStatus, etc.)
├── payment/            # Payment provider interface and the manual implementation
├── repository/         # Spring Data JPA repositories
├── security/           # JWT utilities and filters
├── service/            # Business logic layer
│   └── impl/           # Service implementations
├── util/               # Small shared helpers (paging, emails)
└── validation/         # Custom validation annotations
```

## API Documentation

In the `dev` profile, Swagger UI at `/swagger-ui.html` and the OpenAPI description at `/v3/api-docs` cover every endpoint; to call one that needs a token, press **Authorize** and paste the token that login returned. In other profiles both are off unless `API_DOCS_ENABLED=true`, which makes them public.

### Access rules

| Who | Endpoints |
|---|---|
| Anyone | `POST /api/auth/**`, `GET /api/products/{id}`, `GET /api/products/slug/{slug}`, `GET /api/products/active`, `GET /api/products/search`, `GET /api/products/{id}/reviews`, `GET /api/categories/**` |
| Logged-in users | cart, orders, addresses, favorites, their own reviews, payments for their own orders, `GET /api/payment-methods`, `POST /api/auth/logout-all`, `GET`/`PUT /api/users/me`, `PUT /api/users/me/password` |
| `ADMIN` | `GET /api/products` (all, including inactive), product create/update/delete, stock changes, category creation, order and payment status updates, everything under `/api/admin` |

Failed logins are limited every 15 minutes to 5 per email and IP, 20 per email, and 50 per IP (which stops password spraying across many accounts); further attempts return `429` with a `Retry-After` header. IPs that logged in to an account successfully in the last 30 days are exempt from the per-email and per-IP limits for that account, so neither failures from elsewhere nor a shared IP (office, NAT) blocked for spraying can lock the owner out. A password reset clears the account's counters and its known IPs. Behind a reverse proxy, set `server.tomcat.remoteip.internal-proxies` to the proxy's address; otherwise every client appears to come from the proxy's IP and the per-IP limit applies to all of them. Counters are kept in Redis (emails stored as SHA-256 hashes), so all instances share them and they survive restarts. If Redis is unreachable, limiting fails open: logins keep working and a warning is logged.

### Authentication

#### Register User
```http
POST /api/auth/register
Content-Type: application/json

{
  "email": "user@example.com",
  "password": "password123",
  "firstName": "John",
  "lastName": "Doe",
  "phone": "1234567890"
}
```

Emails are not case-sensitive: they are stored in lower case, so `User@example.com` and `user@example.com` are the same account.

Returns `409` with `"Email already exists"` when the email is taken. This reveals whether an email has an account; it is an accepted risk, kept for a clearer sign-up experience. Login is rate limited (see above), which limits what an attacker can do with a list of known emails.

Field limits: `email` 255 characters, `password` at least 8 characters and at most 72 bytes in UTF-8 (accented letters and emoji take more than one), `firstName` and `lastName` 100, `phone` 20. A password over 72 bytes returns `400` with `"Password must be at most 72 bytes"`, here and when resetting or changing it.

Each client IP may register `REGISTRATION_MAX_PER_IP_PER_HOUR` (default `10`) times per hour; every valid request counts, duplicates included. Over the limit: `429` with a `Retry-After` header and `"Too many registrations from this address. Try again later."`. If Redis is unreachable, the limit fails open. The proxy note under [Access rules](#access-rules) applies here too.

Registering sends a verification email. Unverified users can log in and use the cart, but must verify their email before placing an order.

#### Verify Email
```http
POST /api/auth/verify-email
Content-Type: application/json

{
  "token": "token-from-the-email-link"
}
```

The email links to `EMAIL_VERIFICATION_URL?token=...`. The token works once and expires after 24 hours. Returns `204`, or `400` with `"Invalid or expired verification token"`.

#### Resend Verification Email
```http
POST /api/auth/resend-verification
Content-Type: application/json

{
  "email": "user@example.com"
}
```

Always returns `202`. Only an active, unverified account receives a new link, which replaces the previous one. Each email can request at most 3 every 15 minutes; extra requests are ignored silently.

#### Login
```http
POST /api/auth/login
Content-Type: application/json

{
  "email": "user@example.com",
  "password": "password123"
}
```

Response:
```json
{
  "token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...",
  "email": "user@example.com",
  "firstName": "John",
  "lastName": "Doe"
}
```

#### Log Out Everywhere
```http
POST /api/auth/logout-all
Authorization: Bearer {token}
```

Returns `204` and invalidates every token issued to the user so far, including the one used for this call. Log in again to get a new token.

#### Forgot Password
```http
POST /api/auth/forgot-password
Content-Type: application/json

{
  "email": "user@example.com"
}
```

Always returns `202`, whether or not the email belongs to an account. If it belongs to an active user, they receive an email with a link to `PASSWORD_RESET_URL?token=...`. The token works once, expires after 30 minutes, and asking again replaces the previous one. Each email can request at most 3 resets every 15 minutes; extra requests are ignored silently.

#### Reset Password
```http
POST /api/auth/reset-password
Content-Type: application/json

{
  "token": "token-from-the-email-link",
  "newPassword": "newPassword123"
}
```

Returns `204` and invalidates every token issued to the user so far, so anyone logged in with the old password is logged out. It also marks the email verified and clears the user's failed-login counters, lifting any login lockout. Returns `400` with `"Invalid or expired reset token"` when the token is unknown, already used, or expired.

Emails are sent by SMTP. Outside the `dev` profile, `MAIL_HOST`, `MAIL_FROM`, `PASSWORD_RESET_URL` and `EMAIL_VERIFICATION_URL` are required and the app does not start without them; `MAIL_PORT` defaults to `587` with SMTP auth and STARTTLS on (`MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_SMTP_AUTH`, `MAIL_SMTP_STARTTLS`). Sending is best-effort, so the mail server is left out of `/actuator/health`. In development (`./gradlew bootRun`, `dev` profile), `compose.yaml` runs Mailpit, which catches every email: open http://localhost:8025 to read them.

### Profile

```http
GET /api/users/me
PUT /api/users/me            # body: { "firstName": "John", "lastName": "Doe", "phone": "1234567890" }
PUT /api/users/me/password   # body: { "currentPassword": "...", "newPassword": "..." }
Authorization: Bearer {token}
```

- The profile returns `id`, `email`, `firstName`, `lastName`, `phone`, `emailVerified` and `createdAt`.
- `firstName` and `lastName` are required (at most 100 characters); `phone` is optional (at most 20) and omitting it clears it.
- Changing the password returns `204` and invalidates every token, including the one used. A wrong current password returns `400` with `"Current password is incorrect"` and counts as a failed login, so guessing ends in `429`.

### Products

#### Create Product
```http
POST /api/products
Authorization: Bearer {token}
Content-Type: application/json

{
  "subcategoryId": 1,
  "name": "Laptop Dell XPS 13",
  "description": "High-end laptop",
  "slug": "laptop-dell-xps-13",
  "sku": "DELL-XPS13-001",
  "price": 1299.99,
  "discountPrice": 1199.99,
  "stockQuantity": 50,
  "weight": 1.2,
  "dimensions": "30x20x1.5cm",
  "isActive": true
}
```

#### Get All Products
```http
# Without pagination
GET /api/products

# With pagination
GET /api/products?paginated=true&page=0&size=10&sortBy=price&sortDir=ASC
```

Without `paginated=true`, list endpoints return at most 100 items.

Query Parameters:
- `paginated` - Enable pagination (true/false)
- `page` - Page number (default: 0)
- `size` - Items per page (default: 10, max: 100)
- `sortBy` - Sort field (default: id)
- `sortDir` - Sort direction: ASC or DESC (default: ASC)

#### Get Product by ID
```http
GET /api/products/{id}
```

#### Get Product by Slug
```http
GET /api/products/slug/{slug}
```

#### Get Active Products
```http
GET /api/products/active?paginated=true&page=0&size=20
```

#### Search Products
```http
GET /api/products/search?keyword=laptop&paginated=true
```

#### Update Product (PUT)
```http
PUT /api/products/{id}
Authorization: Bearer {token}
Content-Type: application/json

{
  "subcategoryId": 1,
  "name": "Updated Product Name",
  "description": "Updated description",
  "slug": "updated-slug",
  "sku": "SKU-001",
  "price": 1399.99
}
```

PUT and PATCH never change stock: a body with `stockQuantity` returns `400`. `POST` sets the initial stock.

#### Partial Update (PATCH)
```http
PATCH /api/products/{id}
Authorization: Bearer {token}
Content-Type: application/json

{
  "price": 1099.99
}
```

Updatable fields: `name`, `description`, `slug`, `sku`, `price`, `discountPrice`, `weight`, `dimensions`, `isActive`, `subcategoryId`

Values are type-checked: `isActive` must be a boolean, prices numbers.
`discountPrice` must be lower than `price`. Unknown fields return `400`.

#### Change Stock
```http
PATCH /api/products/{id}/stock
Authorization: Bearer {token}
Content-Type: application/json

{ "change": -3 }
```

`ADMIN` only. Adds or subtracts units and returns the product, so units sold in the meantime are never put back. `change` is a whole number; a missing, zero or fractional one returns `400`; a result below zero returns `409` with `"Stock cannot go below 0: current stock is N"`.

#### Delete Product
```http
DELETE /api/products/{id}
Authorization: Bearer {token}
```

Deactivates the product (it disappears from public reads). Order history is kept.

### Categories

```http
GET  /api/categories                      # active categories with their subcategories
GET  /api/categories/{id}/subcategories
POST /api/categories                      # ADMIN
POST /api/categories/{id}/subcategories   # ADMIN
Content-Type: application/json

{ "name": "Laptops", "slug": "laptops", "description": "optional" }
```

Slugs use lowercase letters, digits and hyphens.

### Addresses

Orders need a shipping and a billing address that belong to the user.

```http
GET    /api/addresses
POST   /api/addresses
PUT    /api/addresses/{id}
DELETE /api/addresses/{id}     # 409 if an order uses it
Authorization: Bearer {token}
Content-Type: application/json

{
  "addressType": "BOTH",
  "streetAddress": "1 Main St",
  "city": "Springfield",
  "stateProvince": "IL",
  "postalCode": "62701",
  "country": "US",
  "isDefault": true
}
```

### Shopping Cart

#### Add to Cart
```http
POST /api/cart/add?productId=1&quantity=2
Authorization: Bearer {token}
```

#### Update Quantity
```http
PUT /api/cart/update?productId=1&quantity=5
Authorization: Bearer {token}
```

#### Get Cart
```http
GET /api/cart
Authorization: Bearer {token}
```

#### Remove from Cart
```http
DELETE /api/cart/remove?productId=1
Authorization: Bearer {token}
```

#### Clear Cart
```http
DELETE /api/cart/clear
Authorization: Bearer {token}
```

### Favorites

```http
GET    /api/favorites?page=0&size=10   # active products, most recently added first (max size 100)
PUT    /api/favorites/{productId}      # 204; repeating it is fine
DELETE /api/favorites/{productId}      # 204, even if it was not a favorite
Authorization: Bearer {token}
```

Adding a missing or inactive product returns `404`.

### Reviews

```http
GET    /api/products/{id}/reviews?page=0&size=10   # public, newest first (max size 100)
PUT    /api/products/{id}/reviews/mine             # create or replace your review
DELETE /api/products/{id}/reviews/mine             # 204, or 404 "Review not found"
```

```json
{ "rating": 5, "title": "Great", "comment": "Does the job" }
```

- `rating` (a whole number from 1 to 5) is required; `title` (max 255) and `comment` (max 5000) are optional. PUT and DELETE need a token.
- The list returns `averageRating` (one decimal, `null` without reviews), `reviewCount` and the `reviews` page. Authors show as first name and last initial (`"Ana G."`).
- `verifiedPurchase` is `true` when the reviewer had a `DELIVERED` order with the product at the time of writing.
- A missing or inactive product returns `404` `"Product not found"`.

### Orders

#### Create Order
```http
POST /api/orders
Authorization: Bearer {token}
Content-Type: application/json

{
  "shippingAddressId": 1,
  "billingAddressId": 1,
  "items": [
    {
      "productId": 1,
      "quantity": 2
    },
    {
      "productId": 2,
      "quantity": 1
    }
  ]
}
```

The customer's email must be verified; otherwise checkout returns `403` with `"Verify your email before placing an order"`.

An order can have at most 100 different products; more returns `400` with `"An order can have at most 100 different products"`.

The ordered products leave the customer's cart; other cart lines stay. A checkout that fails changes nothing.

**Retrying safely:** send an `Idempotency-Key` header with a new random value, such as a UUID, for each order (1 to 100 characters). If no answer arrives, send the same request with the same key: you get the original order back and no more stock is taken. The same key with a different body returns `409` with `"Idempotency-Key was already used for a different order"`.

Order responses include `shippingAddress`, `billingAddress` and, per item, `productId`, `productName` and `productSku`. The order keeps its own copy of all of them from checkout, so editing an address or renaming a product later does not change it.

#### Get My Orders
```http
GET /api/orders/my-orders
GET /api/orders/my-orders?paginated=true&page=0&size=10
Authorization: Bearer {token}
```

Newest first. Without parameters, an array with the newest 100 orders; with `paginated=true`, any page of them (size at most 100).

#### Get Order by ID
```http
GET /api/orders/{id}
Authorization: Bearer {token}
```

#### Cancel My Unpaid Order
```http
POST /api/orders/{id}/cancel
Authorization: Bearer {token}
```

Cancels the caller's own order while it is still `PENDING` (unpaid), returns its stock, and fails any payment in progress. Returns `409` once the order is paid; paid orders are cancelled by an admin.

**Unpaid orders and stock:** checkout takes the stock right away, so unpaid orders are limited:
- An order still `PENDING` after `ORDER_PENDING_TTL` (default `30m`) is cancelled automatically and its stock returns to sale. A background job checks every minute.
- While it waits for an offline payment (`bank_transfer`, `cash_on_delivery`), the limit is `ORDER_OFFLINE_PENDING_TTL` (default `7d`) instead. The app does not start if this one is shorter. If the payment fails, the first limit applies again, so an older order is cancelled at the next check.
- A customer may have at most `ORDER_MAX_PENDING_PER_USER` (default `3`) unpaid orders. Another checkout returns `409` with `"You have too many unpaid orders. Pay or cancel one before placing another."`
- Those orders may hold at most `ORDER_MAX_PENDING_UNITS_PER_USER` (default `100`) units in total, the new order included. More returns `409` with `"Unpaid orders can hold at most 100 units in total. Order fewer units, or pay or cancel another order first."` Raise it if customers buy in bulk.

#### Update Order Status
```http
PATCH /api/orders/{id}/status?status=PROCESSING
Authorization: Bearer {token}
```

Valid statuses: `PENDING`, `PROCESSING`, `SHIPPED`, `DELIVERED`, `CANCELLED`, `REFUNDED`

### Payments

```http
GET   /api/payment-methods
POST  /api/orders/{orderId}/payments        # body: { "paymentMethodId": 1 }
GET   /api/orders/{orderId}/payments
PATCH /api/payments/{id}/status?status=COMPLETED   # ADMIN: COMPLETED, FAILED, REFUNDED
Authorization: Bearer {token}
```

- `GET /api/payment-methods` returns `offline: true` for methods paid outside the application. An admin confirms those payments, or moves a cash-on-delivery order to `PROCESSING` to ship it before it is paid.
- Only `PENDING` orders can be paid, for their full total. An order has at most one active (`PENDING` or `COMPLETED`) payment; a second attempt returns `409`.
- Status changes: `PENDING` → `COMPLETED` or `FAILED`; `COMPLETED` → `REFUNDED`.
- A `COMPLETED` payment moves a `PENDING` order to `PROCESSING`. A payment of a `CANCELLED` or `REFUNDED` order cannot be completed (`409`).
- Refunding a payment is allowed only for a `DELIVERED` order, which then moves to `REFUNDED`; for earlier orders, cancel the order instead (`409` otherwise).
- Cancelling an order fails its `PENDING` payments and refunds its `COMPLETED` ones; refunding an order refunds its `COMPLETED` payment.
- A refund that the provider has not confirmed leaves the payment in `REFUND_PENDING`, while the order is already cancelled or refunded. Find these payments with `GET /api/admin/payments?status=REFUND_PENDING` and repeat the refund with `PATCH /api/payments/{id}/status?status=REFUNDED`. `REFUND_PENDING` cannot be set by hand.
- If the provider fails to start a payment, it becomes `FAILED`, the request returns `502` with `"The payment provider is unavailable. Try again later."`, and the customer can pay again. If the order is cancelled while the provider is taking the money, the money is refunded.
- Order and payment status changes lock the order row, so they cannot race each other.
- Payments are recorded by `ManualPaymentGateway` (transaction ids `MANUAL-...`), which contacts nobody: an admin confirms payments and returns the money of refunds by hand. To use a provider, implement `PaymentGateway` (`initiate` and `refund`) and register it as a `@Primary` bean. `initiate` may throw only if no money was taken, and repeating a `refund` must not return the money twice.

### Order Administration

```http
GET /api/admin/orders?status=PROCESSING&page=0&size=10
GET /api/admin/orders/{id}
GET /api/admin/payments?status=PENDING&page=0&size=10
Authorization: Bearer {admin token}
```

- The lists are pages, newest first (size at most 100). `status` is optional; an unknown one returns `400`.
- An order has the fields its customer sees plus `customer` (`id`, `email`, `firstName`, `lastName`, `phone`) and `payments`. A payment also has `orderNumber` and `customerEmail`.

To process a bank transfer: find the payment with `status=PENDING`, confirm it with `PATCH /api/payments/{id}/status?status=COMPLETED`, which moves the order to `PROCESSING`, then ship it with `PATCH /api/orders/{id}/status?status=SHIPPED`.

### Order totals

`totalAmount = subtotal + taxAmount + shippingCost`, where `taxAmount = subtotal × TAX_RATE` (rounded half-up to cents) and `shippingCost = SHIPPING_FEE`. Both default to `0`.

## Caching Strategy

Redis caching is automatically applied to product queries:

### Cached Operations
- `getProductById(Long id)` - key `id:{id}`
- `getProductBySlug(String slug)` - key `slug:{slug}`

Pages and searches are not cached, so every sort order and keyword is always correct.

### Cache Invalidation
The whole `products` cache is cleared on product create, update, patch, stock change and delete, and when
an order is placed or its status changes (stock changes). The request waits for that, so its answer never
arrives before the new stock is visible. If Redis is unavailable, reads fall back to the database.

**Cache TTL:** 10 minutes

## Database Schema

The database includes 13 normalized tables:

- `users` - User accounts
- `addresses` - Shipping/billing addresses
- `categories` - Product categories
- `subcategories` - Product subcategories
- `products` - Product information
- `product_images` - Product image URLs
- `favorites` - User wishlists
- `shopping_carts` - Shopping cart items
- `orders` - Order headers
- `order_items` - Order line items
- `payment_methods` - Saved payment methods
- `payments` - Payment transactions
- `product_reviews` - Product ratings and reviews

All tables include:
- Optimized indexes
- Foreign key constraints
- Automatic `created_at` and `updated_at` timestamps, stored with their time zone and returned in UTC
- Triggers for `updated_at` fields

## Configuration

### Environment variables

| Variable | Required | Purpose |
|---|---|---|
| `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD` | outside `bootRun` | PostgreSQL connection |
| `JWT_SECRET` | yes (except `dev` profile) | HS256 signing key, 32+ characters |
| `JWT_EXPIRATION_MS` | no (default 86400000) | Token lifetime |
| `CORS_ALLOWED_ORIGINS` | no (default `http://localhost:3000`) | Allowed browser origins |
| `API_DOCS_ENABLED` | no (default `false`, `true` in `dev`) | Serves Swagger UI and the OpenAPI description to anyone |
| `REDIS_PASSWORD` | no | Redis password (compose enables `requirepass` when set) |
| `ADMIN_EMAIL`, `ADMIN_PASSWORD` | no | Initial admin account (created with its email verified) |
| `EMAIL_VERIFICATION_URL` | yes (except `dev` and compose, default `http://localhost:3000/verify-email`) | Frontend page that receives the verification token |
| `REGISTRATION_MAX_PER_IP_PER_HOUR` | no (default 10) | Registrations per client IP per hour |
| `TAX_RATE` | no (default 0) | Tax as a fraction of the subtotal, `0`–`1` (e.g. `0.0825`) |
| `SHIPPING_FEE` | no (default 0) | Flat shipping fee per order, `>= 0` |
| `ORDER_PENDING_TTL` | no (default 30m) | Time to pay an order before it is cancelled |
| `ORDER_OFFLINE_PENDING_TTL` | no (default 7d) | The same while waiting for a bank transfer or cash on delivery |
| `ORDER_MAX_PENDING_PER_USER` | no (default 3) | Unpaid orders a customer may have at once |
| `ORDER_MAX_PENDING_UNITS_PER_USER` | no (default 100) | Units those unpaid orders may hold in total |

Registered users default to the `USER` role. Behind a reverse proxy, `X-Forwarded-*` headers are
trusted only from private-network addresses (`server.forward-headers-strategy=native`).

### Docker Compose Services

- `postgres` (16) and `redis` bound to `127.0.0.1`, with healthchecks
- `app` (profile `app`): the containerized API on `127.0.0.1:8080`

## Design Notes

- Services are Spring-managed singletons injected through constructors.
- Checkout locks products in id order (`SELECT ... FOR UPDATE`) and decrements stock in the same transaction; cancelling an order restores it.
- Products are soft-deleted, and orders keep their own copy of addresses, product names and SKUs, to preserve order history.
- Tokens carry the user's token version; "log out everywhere" increments it, so older tokens stop working.
- Payment creation locks the order row, and a partial unique index guarantees one active payment per order.
- The payment provider is never called inside a database transaction. The payment or refund is committed first, then the provider is called, then its answer is stored.

## Development

### Build the Project
```bash
./gradlew build
```

### Run Tests
```bash
./gradlew test
```

Requires Docker with Compose. Spring Boot starts a unique test project from `src/test/resources/compose-test.yaml` with temporary PostgreSQL and Redis storage and random loopback ports. No development services or `.env` are required. Compose tears down the project when the test context closes.

Run `./gradlew test --tests "*CheckoutIntegrationTest"` for authenticated checkout, ownership, rollback and last-unit contention. These tests use MockMvc with the full application, not a separate HTTP server. The concurrency test waits for two blocked PostgreSQL sessions before releasing the product row.

### Database Migrations
Flyway migrations are located in `src/main/resources/db/migration/`

Upgrading a database that already holds data:
- `V5` reads the stored timestamps in the time zone of the JVM that runs it. Run it with the time zone the application has been using.
- Set `EMAIL_VERIFICATION_URL` first (not needed with compose). Without it the application refuses to start, but only after the migrations have run.
- Stop the previous version first: it cannot place orders once `V8` has added the required order columns.
- `V6` stops if an order or payment has no status. The application always sets one, so only a manual change can have left it empty; set it and start the application again.
- `V7` stops if two accounts have the same email in different letter case. The error names their ids; change or remove the extra accounts and start the application again.
- `V12` adds email verification and marks every existing account verified.

Migrations run automatically on application startup.

## Monitoring

### View Docker Logs
```bash
docker-compose logs -f
```

### Connect to PostgreSQL
```bash
docker exec -it <postgres-container> psql -U myuser -d ecommerce
```

### Connect to Redis CLI
```bash
docker exec -it <redis-container> redis-cli
```

### Monitor Cache
```bash
# Inside Redis CLI
KEYS *
GET products::<key>
TTL products::<key>
```

## Stop Services

```bash
# Stop services
docker-compose down

# Stop and remove volumes
docker-compose down -v
```

## API Response Format

### Success Response
```json
{
  "id": 1,
  "name": "Product Name",
  "price": 99.99,
  "createdAt": "2025-01-15T10:30:00Z"
}
```

### Paginated Response
```json
{
  "content": [...],
  "pageable": {
    "pageNumber": 0,
    "pageSize": 10
  },
  "totalPages": 5,
  "totalElements": 50,
  "size": 10,
  "number": 0
}
```

### Error Response
```json
{
  "timestamp": "2025-01-15T10:30:00Z",
  "status": 404,
  "error": "Not Found",
  "message": "Product not found"
}
```

| Status | When |
|---|---|
| 400 | Validation errors (with an `errors` map), malformed JSON, bad parameters |
| 401 | Missing, invalid or expired token; wrong credentials |
| 403 | Authenticated but not allowed; placing an order with an unverified email |
| 404 | Resource not found (or not owned by the user) |
| 409 | Duplicate email, slug or SKU; deleting data still in use; paying an order that is not pending or already has an active payment |
| 429 | Too many failed logins or registrations |
| 502 | The payment provider failed to start a payment |

## License

This project is licensed under the MIT License.

## Contributing

1. Fork the repository
2. Create a feature branch (`git checkout -b feature/amazing-feature`)
3. Commit your changes (`git commit -m 'Add some amazing feature'`)
4. Push to the branch (`git push origin feature/amazing-feature`)
5. Open a Pull Request

## Support

For issues and questions, please open an issue on GitHub.
