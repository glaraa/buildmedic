package dev.buildmedic.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import com.sun.net.httpserver.HttpServer;
import dev.buildmedic.model.FailureCategory;
import dev.buildmedic.model.FailureEvidence;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class OllamaClientTest {
    @Test
    void parsesStructuredAdviceFromLocalOllamaApi() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/chat", exchange -> {
            exchange.getRequestBody().readAllBytes();
            byte[] body = """
                    {"message":{"content":"{\\"diagnosis\\":\\"Wrong expected value\\",\\"evidence\\":\\"expected 4 but got 5\\",\\"confidence\\":\\"high\\",\\"unifiedDiff\\":\\"\\"}"}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            OllamaClient client = new OllamaClient(
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort()), "test-model");
            var advice = client.advise(new FailureEvidence(FailureCategory.TEST, "expected 4 but got 5"),
                    "class CalculatorTest {}", "examples/ci-fixture");
            assertEquals("Wrong expected value", advice.diagnosis());
            assertEquals("high", advice.confidence());
            assertEquals("", advice.unifiedDiff());
        } finally {
            server.stop(0);
        }
    }
}
