# E-Commerce API - Guía de Uso

## 🚀 Iniciar la Aplicación

### 1. Ejecutar con Gradle
```bash
./gradlew bootRun
```

`bootRun` levanta PostgreSQL y Redis desde `compose.yaml` y usa el perfil `dev`, que incluye un
secreto JWT solo para desarrollo. La aplicación estará disponible en `http://localhost:8080` y su
documentación interactiva (Swagger UI) en `http://localhost:8080/swagger-ui.html`. En otros perfiles la
documentación está desactivada, salvo con `API_DOCS_ENABLED=true`, que la hace pública.

### 2. Ejecutar como contenedor
```bash
docker compose --profile app up -d --build
```

El contenedor usa el perfil por defecto (producción): `JWT_SECRET` debe estar en `.env` o no arranca.

## 📋 Endpoints Principales

### Autenticación

#### Registrar Usuario
```bash
POST /api/auth/register
Content-Type: application/json

{
  "email": "usuario@ejemplo.com",
  "password": "password123",
  "firstName": "Juan",
  "lastName": "Pérez",
  "phone": "1234567890"
}
```

El email no distingue mayúsculas: se guarda en minúsculas, así que `Usuario@ejemplo.com` y `usuario@ejemplo.com` son la misma cuenta.

Límites: `email` 255 caracteres; `password` mínimo 8 caracteres y máximo 72 bytes en UTF-8 (las letras acentuadas y los emojis ocupan más de uno); `firstName` y `lastName` 100; `phone` 20. Una contraseña de más de 72 bytes devuelve `400` con `"Password must be at most 72 bytes"`, también al restablecerla o cambiarla.

Cada IP puede registrarse `REGISTRATION_MAX_PER_IP_PER_HOUR` veces por hora (por defecto `10`); cuentan todas las solicitudes válidas, incluidos los duplicados. Al superar el límite se devuelve `429` con `Retry-After` y `"Too many registrations from this address. Try again later."`.

El registro envía un correo de verificación. Sin verificar se puede iniciar sesión y usar el carrito, pero no crear órdenes.

#### Verificar email
```bash
POST /api/auth/verify-email
Content-Type: application/json

{
  "token": "token-del-enlace"
}
```

El correo enlaza a `EMAIL_VERIFICATION_URL?token=...`. El token es de un solo uso y expira en 24 horas. Devuelve `204`, o `400` con `"Invalid or expired verification token"`. Fuera del perfil `dev`, `EMAIL_VERIFICATION_URL` es obligatoria (compose usa por defecto `http://localhost:3000/verify-email`).

#### Reenviar el correo de verificación
```bash
POST /api/auth/resend-verification
Content-Type: application/json

{
  "email": "usuario@ejemplo.com"
}
```

Siempre devuelve `202`. Solo una cuenta activa y sin verificar recibe un enlace nuevo, que invalida el anterior. Máximo 3 solicitudes por email cada 15 minutos.

#### Login
```bash
POST /api/auth/login
Content-Type: application/json

{
  "email": "usuario@ejemplo.com",
  "password": "password123"
}
```

Respuesta:
```json
{
  "token": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9...",
  "email": "usuario@ejemplo.com",
  "firstName": "Juan",
  "lastName": "Pérez"
}
```

#### Cerrar sesión en todos los dispositivos
```bash
POST /api/auth/logout-all
Authorization: Bearer {token}
```

Devuelve `204` e invalida todos los tokens emitidos al usuario, incluido el usado en esta llamada.

#### Olvidé mi contraseña
```bash
POST /api/auth/forgot-password
Content-Type: application/json

{
  "email": "usuario@example.com"
}
```

Siempre devuelve `202`, exista o no la cuenta. Si el email pertenece a un usuario activo, recibe un enlace a `PASSWORD_RESET_URL?token=...`. El token es de un solo uso y expira en 30 minutos; solicitar otro invalida el anterior. Máximo 3 solicitudes por email cada 15 minutos.

#### Restablecer contraseña
```bash
POST /api/auth/reset-password
Content-Type: application/json

{
  "token": "token-del-enlace",
  "newPassword": "nuevaPassword123"
}
```

Devuelve `204`, invalida todos los tokens JWT emitidos al usuario, marca el email como verificado y limpia sus intentos de login fallidos (levanta el bloqueo). Devuelve `400` con `"Invalid or expired reset token"` si el token no existe, ya se usó o expiró.

### Perfil

```bash
GET /api/users/me
PUT /api/users/me            # { "firstName": "Juan", "lastName": "Pérez", "phone": "1234567890" }
PUT /api/users/me/password   # { "currentPassword": "...", "newPassword": "..." }
Authorization: Bearer {token}
```

- El perfil devuelve `id`, `email`, `firstName`, `lastName`, `phone`, `emailVerified` y `createdAt`.
- `firstName` y `lastName` son obligatorios (máximo 100 caracteres); `phone` es opcional (máximo 20) y, si se omite, se borra.
- Cambiar la contraseña devuelve `204` e invalida todos los tokens, incluido el usado. Una contraseña actual incorrecta devuelve `400` con `"Current password is incorrect"` y cuenta como login fallido, así que probar contraseñas termina en `429`.

### Productos

#### Crear Producto (requiere autenticación)
```bash
POST /api/products
Authorization: Bearer {token}
Content-Type: application/json

{
  "subcategoryId": 1,
  "name": "Laptop Dell XPS 13",
  "description": "Laptop de alta gama",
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

#### Obtener Productos (sin paginación)
```bash
GET /api/products
```

#### Obtener Productos (con paginación)
```bash
GET /api/products?paginated=true&page=0&size=10&sortBy=price&sortDir=ASC
```

Parámetros de paginación:
- `paginated`: true/false (activa la paginación)
- `page`: número de página (default: 0)
- `size`: elementos por página (default: 10)
- `sortBy`: campo para ordenar (default: id)
- `sortDir`: ASC o DESC (default: ASC)

Respuesta paginada:
```json
{
  "content": [...],
  "pageable": {...},
  "totalPages": 5,
  "totalElements": 50,
  "size": 10,
  "number": 0
}
```

#### Obtener Productos Activos
```bash
GET /api/products/active?paginated=true&page=0&size=20
```

#### Buscar Productos
```bash
GET /api/products/search?keyword=laptop&paginated=true&page=0&size=10
```

#### Obtener Producto por ID
```bash
GET /api/products/1
```

#### Obtener Producto por Slug
```bash
GET /api/products/slug/laptop-dell-xps-13
```

#### Actualizar Producto Completo (PUT)
```bash
PUT /api/products/1
Authorization: Bearer {token}
Content-Type: application/json

{
  "subcategoryId": 1,
  "name": "Laptop Dell XPS 13 Updated",
  "description": "Descripción actualizada",
  "slug": "laptop-dell-xps-13",
  "sku": "DELL-XPS13-001",
  "price": 1399.99
}
```

PUT y PATCH no modifican el stock: un cuerpo con `stockQuantity` devuelve `400`. El stock inicial se define con `POST`.

#### Actualizar Producto Parcial (PATCH)
```bash
PATCH /api/products/1
Authorization: Bearer {token}
Content-Type: application/json

{
  "price": 1099.99
}
```

Campos que puedes actualizar con PATCH:
- `name`, `description`, `slug`, `sku`
- `price`, `discountPrice`
- `weight`, `dimensions`
- `isActive`, `subcategoryId`

Los valores se validan por tipo: `isActive` debe ser booleano y los precios numéricos.
`discountPrice` debe ser menor que `price`. Un campo desconocido devuelve `400`.

#### Modificar Stock (ADMIN)
```bash
PATCH /api/products/1/stock
Authorization: Bearer {token}
Content-Type: application/json

{ "change": -3 }
```

Suma o resta unidades y devuelve el producto, sin deshacer las ventas realizadas entretanto. `change` es un número entero; si falta, es cero o tiene decimales, devuelve `400`; un resultado menor que cero devuelve `409` con `"Stock cannot go below 0: current stock is N"`.

#### Eliminar Producto
```bash
DELETE /api/products/1
Authorization: Bearer {token}
```

Desactiva el producto (deja de aparecer en las consultas públicas) y conserva el historial de órdenes.

### Categorías

```bash
GET  /api/categories                       # público
GET  /api/categories/1/subcategories       # público
POST /api/categories                       # ADMIN
POST /api/categories/1/subcategories       # ADMIN
Content-Type: application/json

{ "name": "Laptops", "slug": "laptops" }
```

### Direcciones

Una orden necesita direcciones de envío y facturación del propio usuario.

```bash
GET    /api/addresses
POST   /api/addresses
PUT    /api/addresses/1
DELETE /api/addresses/1      # 409 si una orden la usa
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

### Carrito de Compras

#### Agregar al Carrito
```bash
POST /api/cart/add?productId=1&quantity=2
Authorization: Bearer {token}
```

#### Actualizar Cantidad
```bash
PUT /api/cart/update?productId=1&quantity=5
Authorization: Bearer {token}
```

#### Obtener Carrito
```bash
GET /api/cart
Authorization: Bearer {token}
```

#### Eliminar del Carrito
```bash
DELETE /api/cart/remove?productId=1
Authorization: Bearer {token}
```

#### Vaciar Carrito
```bash
DELETE /api/cart/clear
Authorization: Bearer {token}
```

### Favoritos

```bash
GET    /api/favorites?page=0&size=10   # productos activos, los añadidos más recientemente primero (máximo 100)
PUT    /api/favorites/1                # 204; se puede repetir
DELETE /api/favorites/1                # 204, aunque no fuera favorito
Authorization: Bearer {token}
```

Añadir un producto inexistente o inactivo devuelve `404`.

### Reseñas

```bash
GET    /api/products/1/reviews?page=0&size=10   # público, las más recientes primero (máximo 100)
PUT    /api/products/1/reviews/mine             # crea o reemplaza su reseña
DELETE /api/products/1/reviews/mine             # 204, o 404 "Review not found"
```

```json
{ "rating": 5, "title": "Excelente", "comment": "Cumple su función" }
```

- `rating` (un número entero de 1 a 5) es obligatorio; `title` (máximo 255) y `comment` (máximo 5000) son opcionales. PUT y DELETE requieren token.
- La consulta devuelve `averageRating` (un decimal, `null` sin reseñas), `reviewCount` y la página `reviews`. El autor se muestra con el nombre y la inicial del apellido (`"Ana G."`).
- `verifiedPurchase` es `true` si, al escribir la reseña, el autor tenía una orden `DELIVERED` con el producto.
- Un producto inexistente o inactivo devuelve `404` `"Product not found"`.

### Órdenes

#### Crear Orden
```bash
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

El email del cliente debe estar verificado; si no, devuelve `403` con `"Verify your email before placing an order"`.

Una orden puede tener como máximo 100 productos distintos; si no, devuelve `400`.

Los productos ordenados se quitan del carrito del cliente; el resto se mantiene. Un checkout fallido no cambia nada.

Para reintentar sin duplicar la orden, enviar el encabezado `Idempotency-Key` con un valor aleatorio nuevo por orden, por ejemplo un UUID (de 1 a 100 caracteres). Si no llega respuesta, repetir la misma solicitud con la misma clave: devuelve la orden original y no descuenta más stock. La misma clave con otro contenido devuelve `409` con `"Idempotency-Key was already used for a different order"`.

La respuesta incluye `shippingAddress`, `billingAddress` y, por cada artículo, `productId`, `productName` y `productSku`. La orden guarda su propia copia de esos datos, así que editar una dirección o renombrar un producto después no la modifica.

#### Obtener Mis Órdenes
```bash
GET /api/orders/my-orders
GET /api/orders/my-orders?paginated=true&page=0&size=10
Authorization: Bearer {token}
```

De la más reciente a la más antigua. Sin parámetros devuelve un arreglo con las 100 más recientes; con `paginated=true`, cualquier página (tamaño máximo 100).

#### Obtener Orden por ID
```bash
GET /api/orders/1
Authorization: Bearer {token}
```

#### Cancelar mi orden sin pagar
```bash
POST /api/orders/1/cancel
Authorization: Bearer {token}
```

Cancela una orden propia mientras sigue `PENDING` (sin pagar) y devuelve su stock. Devuelve `409` si la orden ya está pagada.

Las órdenes sin pagar se cancelan automáticamente tras `ORDER_PENDING_TTL` (por defecto `30m`) y su stock vuelve a la venta. Mientras esperan un pago fuera de línea (`bank_transfer`, `cash_on_delivery`), el límite es `ORDER_OFFLINE_PENDING_TTL` (por defecto `7d`); si ese pago falla, vuelve a aplicarse el primero. Cada cliente puede tener como máximo `ORDER_MAX_PENDING_PER_USER` (por defecto `3`) órdenes sin pagar, que en conjunto pueden retener hasta `ORDER_MAX_PENDING_UNITS_PER_USER` (por defecto `100`) unidades; si no, el checkout devuelve `409`.

#### Actualizar Estado de Orden (PATCH)
```bash
PATCH /api/orders/1/status?status=PROCESSING
Authorization: Bearer {token}
```

Estados válidos:
- `PENDING`
- `PROCESSING`
- `SHIPPED`
- `DELIVERED`
- `CANCELLED`
- `REFUNDED`

### Pagos

```bash
GET   /api/payment-methods
POST  /api/orders/1/payments          # { "paymentMethodId": 1 }
GET   /api/orders/1/payments
PATCH /api/payments/1/status?status=COMPLETED    # ADMIN: COMPLETED, FAILED, REFUNDED
Authorization: Bearer {token}
```

- `GET /api/payment-methods` devuelve `offline: true` para los métodos que se pagan fuera de la aplicación. Un administrador confirma esos pagos, o pasa a `PROCESSING` una orden contra entrega para enviarla antes de cobrarla.
- Solo se pagan órdenes `PENDING`, por su total. Una orden tiene como máximo un pago activo; otro intento devuelve `409`.
- Un pago `COMPLETED` pasa la orden de `PENDING` a `PROCESSING`.
- Un reembolso que el proveedor aún no confirmó deja el pago en `REFUND_PENDING`. Estos pagos se encuentran con `GET /api/admin/payments?status=REFUND_PENDING`, y el reembolso se repite con `PATCH /api/payments/{id}/status?status=REFUNDED`.
- Si el proveedor no puede iniciar un pago, este queda en `FAILED` y la respuesta es `502`; el cliente puede volver a pagar. Si la orden se cancela mientras el proveedor cobra, el dinero se reembolsa.
- Los pagos se registran de forma manual (`MANUAL-...`): un administrador los confirma y devuelve el dinero de los reembolsos por su cuenta. Para usar un proveedor, implementar `PaymentGateway` (`initiate` y `refund`) como bean `@Primary`.

### Administración de órdenes (ADMIN)

```bash
GET /api/admin/orders?status=PROCESSING&page=0&size=10
GET /api/admin/orders/1
GET /api/admin/payments?status=PENDING&page=0&size=10
Authorization: Bearer {token}
```

- Las listas son páginas, de lo más reciente a lo más antiguo (tamaño máximo 100). `status` es opcional; un valor desconocido devuelve `400`.
- Una orden incluye lo que ve su cliente más `customer` (`id`, `email`, `firstName`, `lastName`, `phone`) y `payments`. Un pago incluye también `orderNumber` y `customerEmail`.

Para procesar una transferencia: buscar el pago con `status=PENDING`, confirmarlo con `PATCH /api/payments/{id}/status?status=COMPLETED`, que pasa la orden a `PROCESSING`, y enviarla con `PATCH /api/orders/{id}/status?status=SHIPPED`.

### Impuestos y envío

`totalAmount = subtotal + taxAmount + shippingCost`. Se configuran con `TAX_RATE` (fracción, p. ej. `0.0825`) y `SHIPPING_FEE` (monto fijo); ambos valen `0` por defecto.

## 🔄 Características Implementadas

### ✅ Redis Caching
- Se cachean las consultas de un producto por ID y por slug
- Las páginas y búsquedas no se cachean
- El cache se invalida al modificar productos y cuando una orden cambia el stock
- Si Redis falla, las lecturas usan la base de datos
- TTL de cache: 10 minutos

### ✅ Paginación
- Disponible en endpoints de productos
- Parámetros configurables: page, size, sortBy, sortDir
- Compatible con búsqueda

### ✅ PATCH Endpoints
- Actualización parcial de productos
- Solo envía los campos que quieres actualizar
- Actualización de estado de órdenes

### ✅ Flyway Migrations
- Migraciones de base de datos versionadas
- Schema automáticamente creado al iniciar
- Located en `src/main/resources/db/migration`

### ✅ JWT Authentication
- Tokens con expiración de 24 horas
- Incluir en header: `Authorization: Bearer {token}`

### ✅ Seguridad
- El catálogo (productos activos, búsqueda, categorías) es público
- Errores de cliente con su código correcto: 400, 401, 403, 404, 409
- Máximo 5 intentos fallidos de login por email e IP, 20 por email y 50 por IP cada 15 minutos; luego `429` con `Retry-After`. Las IPs desde las que una cuenta inició sesión con éxito en los últimos 30 días quedan exentas de los límites por email y por IP para esa cuenta
- Admin inicial con `ADMIN_EMAIL` y `ADMIN_PASSWORD` (nunca promueve una cuenta existente)

## 🗃️ Base de Datos

La base de datos se crea automáticamente con Flyway. Incluye:
- 13 tablas normalizadas (3NF)
- Índices optimizados
- Triggers para updated_at
- Constraints y foreign keys

## 🔧 Configuración

### application.properties
```properties
# Database
spring.datasource.url=jdbc:postgresql://localhost:5432/ecommerce

# Redis
spring.data.redis.host=localhost
spring.data.redis.port=6379

# JWT
jwt.secret=your-secret-key
jwt.expiration=86400000
```

## 📊 Monitoreo

### Ver logs de Docker Compose
```bash
docker-compose logs -f
```

### Conectar a PostgreSQL
```bash
docker exec -it <postgres-container> psql -U myuser -d ecommerce
```

### Conectar a Redis CLI
```bash
docker exec -it <redis-container> redis-cli
```

## 🛑 Detener Servicios

```bash
docker-compose down
```

Para eliminar también los volúmenes:
```bash
docker-compose down -v
```
