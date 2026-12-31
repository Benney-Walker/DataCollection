package com.bynexlabs.datacollection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

/** Sends only requests that change nothing: the ids don't exist and the bodies are refused. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.security.user.name=admin", "spring.security.user.password=admin", "app.allowed-origins=http://pages.test"})
class SecurityTests {
    static {
        // Lets the test set the Origin header.
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "origin,access-control-request-method,access-control-request-headers");
    }

    private static final String NOBODY = "00000000-0000-0000-0000-000000000000";

    @Value("${local.server.port}")
    int port;

    private HttpResponse<String> send(String method, String path, String login, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path.replace("NOBODY", NOBODY)))
                .header("Content-Type", "application/json")
                .method(method, method.equals("GET") || method.equals("OPTIONS") ? BodyPublishers.noBody() : BodyPublishers.ofString("{}"));
        if (login != null) {
            request.header("Authorization", "Basic " + Base64.getEncoder().encodeToString(login.getBytes(StandardCharsets.UTF_8)));
        }
        if (headers.length > 0) request.headers(headers);
        return HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofString());
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /api/login",
            "POST, /api/assemblies",
            "PUT, /api/assemblies/0",
            "GET, /api/assemblies/0/submissions",
            "POST, /api/assemblies/0/import",
            "PUT, /api/submissions/NOBODY/assembly",
            "GET, /api/duplicates",
            "GET, /api/duplicates/",
            "POST, /api/duplicates/resolve",
    })
    void adminRequestsNeedTheLogin(String method, String path) throws Exception {
        HttpResponse<String> refused = send(method, path, null);
        assertEquals(401, refused.statusCode());
        assertEquals("{\"error\":\"Log in as the admin first.\"}", refused.body());
        assertNull(refused.headers().firstValue("WWW-Authenticate").orElse(null));
        assertEquals(401, send(method, path, "admin:wrong").statusCode());
        assertNotEquals(401, send(method, path, "admin:admin").statusCode());
    }

    @ParameterizedTest
    @CsvSource({
            "GET, /api/health, 200",
            "GET, /api/assemblies, 200",
            "GET, /api/assemblies/0/members?search=a, 200",
            "GET, /api/submissions/NOBODY, 404",
            "POST, /api/submissions, 400",
            "PUT, /api/submissions/NOBODY, 400",
    })
    void collectorsNeedNoLogin(String method, String path, int status) throws Exception {
        assertEquals(status, send(method, path, null).statusCode());
    }

    /** The browser asks this first, without the login, before it sends an admin request from the pages' own address. */
    @Test
    void thePagesMaySendTheLogin() throws Exception {
        HttpResponse<String> answer = send("OPTIONS", "/api/duplicates", null, "Origin", "http://pages.test",
                "Access-Control-Request-Method", "GET", "Access-Control-Request-Headers", "authorization");
        assertEquals(200, answer.statusCode());
        assertEquals("http://pages.test", answer.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
        assertEquals("authorization", answer.headers().firstValue("Access-Control-Allow-Headers").orElse(null));
        // A refusal must be readable by the page too, or it can't tell a wrong login from a dropped connection.
        assertEquals("http://pages.test", send("GET", "/api/duplicates", null, "Origin", "http://pages.test")
                .headers().firstValue("Access-Control-Allow-Origin").orElse(null));
    }
}
