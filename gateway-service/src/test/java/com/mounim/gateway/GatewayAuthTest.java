package com.mounim.gateway;

import com.fasterxml.jackson.databind.*;
import com.sun.net.httpserver.HttpServer;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.SignedJWT;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.interfaces.RSAPublicKey;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={"eureka.client.enabled=false","app.security.enabled=true","spring.datasource.url=jdbc:h2:mem:gateway_auth;DB_CLOSE_DELAY=-1"})
class GatewayAuthTest {
    static final Path directory;
    static final HttpServer backend;
    static final KeyPair keys;
    static {
        try {
            directory=Files.createTempDirectory("ebank-gateway-keys-");
            var generator=KeyPairGenerator.getInstance("RSA"); generator.initialize(2048); keys=generator.generateKeyPair();
            Files.write(directory.resolve("public.der"),keys.getPublic().getEncoded()); Files.write(directory.resolve("private.der"),keys.getPrivate().getEncoded());
            Files.writeString(directory.resolve("service-token.txt"),"long-test-token-used-for-internal-services-only-12345");
            backend=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
            backend.createContext("/",exchange -> {
                boolean valid=false;
                try { var jwt=SignedJWT.parse(exchange.getRequestHeaders().getFirst("Authorization").substring(7)); valid=jwt.verify(new RSASSAVerifier((RSAPublicKey)keys.getPublic())); } catch(Exception ignored) { }
                var body=("{\"signed\":"+valid+",\"cookieForwarded\":"+(exchange.getRequestHeaders().getFirst("Cookie")!=null)+"}").getBytes(StandardCharsets.UTF_8);
                    if (valid && exchange.getRequestURI().getPath().startsWith("/credits")) {
                        try {
                            var backendClaims = SignedJWT.parse(exchange.getRequestHeaders().getFirst("Authorization").substring(7));
                            body = backendClaims.getJWTClaimsSet().toString().getBytes(StandardCharsets.UTF_8);
                        } catch (Exception invalidClaim) {
                            throw new java.io.IOException(invalidClaim);
                        }
                    }
                exchange.getResponseHeaders().add("Content-Type","application/json"); exchange.sendResponseHeaders(200,body.length);
                try(var out=exchange.getResponseBody()){out.write(body);}
            }); backend.start();
        } catch(Exception e){throw new ExceptionInInitializerError(e);}
    }
    @DynamicPropertySource static void config(DynamicPropertyRegistry registry){
        registry.add("app.keys-dir",directory::toString);
        for(String name:List.of("customer-service","ebank-service","ai-agent-service","credit-service")) registry.add("spring.cloud.discovery.client.simple.instances."+name+"[0].uri",()->"http://127.0.0.1:"+backend.getAddress().getPort());
    }
    @AfterAll static void stop(){backend.stop(0);}
    @LocalServerPort int port;
    final ObjectMapper mapper=new ObjectMapper();
    final String password="Secure-initial-password-42!";
    HttpClient client(){return HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();}
    HttpResponse<String> request(HttpClient client,String method,String path,String csrf,String body,String type) throws Exception {
        var builder=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).header("Accept","application/json");
        if(csrf!=null) builder.header("X-CSRF-TOKEN",csrf);
        if(body!=null)builder.header("Content-Type",type);
        return client.send(builder.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    JsonNode state(HttpClient client)throws Exception{return mapper.readTree(request(client,"GET","/auth/state",null,null,null).body());}
    HttpResponse<String> post(HttpClient client,String path,String csrf,Object value)throws Exception{return request(client,"POST",path,csrf,mapper.writeValueAsString(value),"application/json");}
    String login(HttpClient client,String email,String pass)throws Exception{
        String token=state(client).get("csrfToken").asText();
        var response=request(client,"POST","/auth/login",token,"username="+URLEncoder.encode(email,StandardCharsets.UTF_8)+"&password="+URLEncoder.encode(pass,StandardCharsets.UTF_8),"application/x-www-form-urlencoded");
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(200);
        return state(client).get("csrfToken").asText();
    }
    @Test void completeSetupSessionCsrfRolesRevocationAndSignedBackendCalls()throws Exception{
        var admin=client(); var first=state(admin); assertThat(first.get("needsSetup").asBoolean()).isTrue();
        var setup=Map.of("name","Admin","email","admin@example.test","password",password);
        assertThat(post(admin,"/auth/setup",null,setup).statusCode()).isEqualTo(403);
        String csrf=first.get("csrfToken").asText();
        assertThat(post(admin,"/auth/setup",csrf,setup).statusCode()).isEqualTo(201);
        assertThat(post(admin,"/auth/setup",csrf,setup).statusCode()).isEqualTo(409);
        csrf=login(admin,"admin@example.test",password);
        assertThat(state(admin).get("user").get("role").asText()).isEqualTo("ADMIN");
        var forwarded=mapper.readTree(request(admin,"GET","/customers",null,null,null).body());
        assertThat(forwarded.get("signed").asBoolean()).isTrue(); assertThat(forwarded.get("cookieForwarded").asBoolean()).isFalse();
        verifyCreditRoles(admin, csrf);
        assertThat(post(admin,"/customers",null,Map.of()).statusCode()).isEqualTo(403);
        var viewerCreation=post(admin,"/auth/users",csrf,Map.of("name","Reader","email","reader@example.test","password",password,"role","VIEWER"));
        assertThat(viewerCreation.statusCode()).withFailMessage(viewerCreation.body()).isEqualTo(201);
        var viewerId=mapper.readTree(viewerCreation.body()).get("id").asText();
        assertThat(viewerCreation.body()).doesNotContain(password,"passwordHash");
        var viewer=client(); String readerCsrf=login(viewer,"reader@example.test",password);
        assertThat(request(viewer,"GET","/customers",null,null,null).statusCode()).isEqualTo(200);
        assertThat(post(viewer,"/customers",readerCsrf,Map.of()).statusCode()).isEqualTo(403);
        assertThat(request(viewer,"GET","/auth/users",null,null,null).statusCode()).isEqualTo(403);
        assertThat(request(admin,"PUT","/auth/users/"+viewerId,csrf,mapper.writeValueAsString(Map.of("name","Reader","role","VIEWER","enabled",false)),"application/json").statusCode()).isEqualTo(200);
        assertThat(request(viewer,"GET","/customers",null,null,null).statusCode()).isEqualTo(401);
        var adminId=state(admin).get("user").get("id").asText();
        assertThat(request(admin,"PUT","/auth/users/"+adminId,csrf,mapper.writeValueAsString(Map.of("name","Admin","role","VIEWER","enabled",true)),"application/json").statusCode()).isEqualTo(409);
        assertThat(post(admin,"/auth/password",csrf,Map.of("currentPassword",password,"newPassword","Different-secure-password-42!")).statusCode()).isEqualTo(200);
        assertThat(request(admin,"GET","/customers",null,null,null).statusCode()).isEqualTo(401);
        csrf=login(admin,"admin@example.test","Different-secure-password-42!");
        assertThat(post(admin,"/auth/logout",csrf,Map.of()).statusCode()).isEqualTo(200);
        assertThat(request(admin,"GET","/customers",null,null,null).statusCode()).isEqualTo(401);
    }

    void verifyCreditRoles(HttpClient admin, String csrf) throws Exception {
        var clientData = Map.of("name", "Credit client", "email", "credit-client@example.test", "password", password,
                "role", "CLIENT", "customerId", 41L);
        var creation = post(admin, "/auth/users", csrf, clientData);
        assertThat(creation.statusCode()).withFailMessage(creation.body()).isEqualTo(201);
        String clientId = mapper.readTree(creation.body()).path("id").asText();
        var reused = Map.of("name", "Other client", "email", "other@example.test", "password", password,
                "role", "CLIENT", "customerId", 41L);
        assertThat(post(admin, "/auth/users", csrf, reused).statusCode()).isEqualTo(409);
        var advisorData = Map.of("name", "Credit advisor", "email", "advisor@example.test", "password", password, "role", "CONSEILLER");
        var advisorCreation = post(admin, "/auth/users", csrf, advisorData);
        assertThat(advisorCreation.statusCode()).isEqualTo(201);
        String advisorId = mapper.readTree(advisorCreation.body()).path("id").asText();

        var client = client();
        String clientCsrf = login(client, "credit-client@example.test", password);
        assertThat(post(client, "/credits", null, Map.of()).statusCode()).isEqualTo(403);
        var deposit = post(client, "/credits", clientCsrf, Map.of());
        assertThat(deposit.statusCode()).withFailMessage(deposit.body()).isEqualTo(200);
        var forwarded = mapper.readTree(deposit.body());
        assertThat(forwarded.path("customer_id").asLong()).isEqualTo(41);
        assertThat(forwarded.path("user_id").asText()).isEqualTo(clientId);
        assertThat(forwarded.has("credit_channel")).isFalse();
        assertThat(request(client, "GET", "/customers", null, null, null).statusCode()).isEqualTo(403);
        assertThat(request(client, "GET", "/credits/dashboard", null, null, null).statusCode()).isEqualTo(403);
        assertThat(request(client, "PATCH", "/credits/CR-test/accept", clientCsrf, "{}", "application/json").statusCode()).isEqualTo(403);

        var advisor = client();
        String advisorCsrf = login(advisor, "advisor@example.test", password);
        var decision = request(advisor, "PATCH", "/credits/CR-test/accept", advisorCsrf, "{}", "application/json");
        assertThat(decision.statusCode()).isEqualTo(200);
        var advisorClaims = mapper.readTree(decision.body());
        assertThat(advisorClaims.path("user_id").asText()).isEqualTo(advisorId);
        assertThat(advisorClaims.has("customer_id")).isFalse();
        assertThat(post(advisor, "/credits", advisorCsrf, Map.of()).statusCode()).isEqualTo(403);
    }
}
