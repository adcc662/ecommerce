package com.example.ecommerce;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;

@SpringBootTest(properties = {
        "spring.docker.compose.skip.in-tests=false",
        "spring.docker.compose.file=src/test/resources/compose-test.yaml",
        "spring.docker.compose.arguments[0]=--project-name=checkout-${random.uuid}",
        "spring.docker.compose.stop.command=down",
        "app.admin.email=",
        "app.admin.password=",
        "app.pricing.tax-rate=0.0825",
        "app.pricing.shipping-fee=5.99",
        "app.orders.max-pending-per-user=3",
        "jwt.secret=test-only-secret-0123456789abcdef0123456789abcdef",
        "spring.mail.host=localhost",
        "app.mail.from=test@ecommerce.local",
        "app.password-reset.url=http://localhost:3000/reset-password"
})
@AutoConfigureMockMvc
public abstract class IntegrationTest {
}
