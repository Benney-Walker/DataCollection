package com.bynexlabs.datacollection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Sends only requests that change nothing: the ids don't exist and the bodies are refused. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.security.user.name=admin", "spring.security.user.password=admin", "app.allowed-origins=http://pages.test"})
class SecurityTests {
    static {
        // Lets the test set the Origin header.
        System.setProperty("jdk.httpclient.allowRestrictedHeaders", "origin,access-control-request-method,access-control-request-headers");
    }

    private static final String NOBODY = "00000000-0000-0000-0000-000000000000";

    @Autowired
    JdbcClient db;

    @Value("${local.server.port}")
    int port;

    private HttpResponse<String> send(String method, String path, String session, String... headers) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path.replace("NOBODY", NOBODY)))
                .header("Content-Type", "application/json")
                .method(method, method.equals("GET") || method.equals("OPTIONS") ? BodyPublishers.noBody() : BodyPublishers.ofString("{}"));
        if (session != null) request.header("Cookie", session);
        if (headers.length > 0) request.headers(headers);
        return HttpClient.newHttpClient().send(request.build(), BodyHandlers.ofString());
    }

    private HttpResponse<String> login(String password) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/login"))
                .header("Content-Type", "application/x-www-form-urlencoded").header("Origin", "http://pages.test")
                .POST(BodyPublishers.ofString("username=admin&password=" + password)).build();
        return HttpClient.newHttpClient().send(request, BodyHandlers.ofString());
    }

    private String newSession() throws Exception {
        HttpResponse<String> answer = login("admin");
        assertEquals(200, answer.statusCode());
        String cookie = answer.headers().firstValue("Set-Cookie").orElseThrow();
        for (String rule : List.of("HttpOnly", "Secure", "SameSite=Strict")) assertTrue(cookie.contains("; " + rule), cookie);
        return cookie.split(";")[0];
    }

    private long sessions() {
        return db.sql("select count(*) from spring_session").query(Long.class).single();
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
        assertEquals(401, send(method, path, "admin-session=" + NOBODY).statusCode());
        String session = newSession();
        assertNotEquals(401, send(method, path, session).statusCode());
        send("POST", "/api/logout", session);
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

    @Test
    void theServerRemembersTheLoginUntilLogout() throws Exception {
        long before = sessions();
        String session = newSession();
        assertEquals(before + 1, sessions());
        assertEquals(200, send("GET", "/api/duplicates", session).statusCode());
        assertEquals(200, send("GET", "/api/duplicates", session).statusCode());
        assertEquals(200, send("POST", "/api/logout", session).statusCode());
        assertEquals(before, sessions());
        assertEquals(401, send("GET", "/api/duplicates", session).statusCode());
    }

    @Test
    void otherSitesCannotActAsTheAdmin() throws Exception {
        String session = newSession();
        assertEquals(403, send("POST", "/api/duplicates/resolve", session, "Origin", "http://elsewhere.test").statusCode());
        // Reaches the controller, which refuses the empty body.
        assertEquals(400, send("POST", "/api/duplicates/resolve", session, "Origin", "http://pages.test").statusCode());
        send("POST", "/api/logout", session);
    }

    @Test
    void onlyARightLoginStartsASession() throws Exception {
        long before = sessions();
        assertEquals(401, login("wrong").statusCode());
        assertEquals(401, send("GET", "/api/duplicates", null).statusCode());
        assertEquals(200, send("GET", "/api/assemblies", null).statusCode());
        assertEquals(before, sessions());
    }

    /** The browser asks this first, without the login, before it sends a change from the pages' address. */
    @Test
    void thePagesCanReadTheAnswers() throws Exception {
        HttpResponse<String> answer = send("OPTIONS", "/api/duplicates", null, "Origin", "http://pages.test",
                "Access-Control-Request-Method", "GET", "Access-Control-Request-Headers", "content-type");
        assertEquals(200, answer.statusCode());
        assertEquals("http://pages.test", answer.headers().firstValue("Access-Control-Allow-Origin").orElse(null));
        assertEquals("content-type", answer.headers().firstValue("Access-Control-Allow-Headers").orElse(null));
        // A refusal must be readable by the page too, or it can't tell a wrong login from a dropped connection.
        assertEquals("http://pages.test", send("GET", "/api/duplicates", null, "Origin", "http://pages.test")
                .headers().firstValue("Access-Control-Allow-Origin").orElse(null));
    }
}
