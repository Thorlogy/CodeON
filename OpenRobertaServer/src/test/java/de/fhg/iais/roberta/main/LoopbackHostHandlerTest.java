package de.fhg.iais.roberta.main;

import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.eclipse.jetty.server.LocalConnector;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.handler.AbstractHandler;
import org.junit.Assert;
import org.junit.Test;

/** Real HTTP parsing in memory: no database, TCP port or robot is used. */
public class LoopbackHostHandlerTest {
    @Test
    public void acceptsOnlyLiteralLocalAuthoritiesAndValidPorts() {
        String[] allowed = {"localhost", "LOCALHOST:1999", "127.0.0.1", "127.0.0.1:1996", "[::1]", "[::1]:65535", "localhost:1"};
        for ( String authority : allowed ) {
            Assert.assertTrue(authority, LoopbackHostHandler.isAllowedAuthority(authority));
        }
        String[] rejected = {null, "", "example.org", "localhost.example.org", "127.0.0.1.example.org", "127.1", "2130706433",
            "0.0.0.0", "192.168.1.1", "[::]", "[::ffff:127.0.0.1]", "::1", "localhost.", " localhost", "localhost ",
            "http://localhost", "user@localhost", "localhost/path", "localhost?x", "localhost#x", "localhost,localhost",
            "localhost:", "localhost:0", "localhost:65536", "localhost:123456", "localhost:+1999", "localhost:-1",
            "localhost:1999:80", "localhost:abc", "localhost:\u0661", "[::1]evil", "[::1]:", "[::1]:0", "[::1]:65536"};
        for ( String authority : rejected ) {
            Assert.assertFalse(String.valueOf(authority), LoopbackHostHandler.isAllowedAuthority(authority));
        }
    }

    @Test
    public void localHostsReachStaticAndRestRoutesForAllConfigurationModes() throws Exception {
        try ( Harness harness = new Harness() ) {
            String[] paths = {"/", "/rest/robot/rcx", "/rest/robot/cozmo", "/rest/robot/apitor", "/rest/robot/edisonv2", "/rest/robot/rcj"};
            String[] hosts = {"localhost:1999", "127.0.0.1:1996", "[::1]:1999", "LOCALHOST"};
            for ( String host : hosts ) {
                for ( String path : paths ) {
                    String response = harness.request("GET " + path + " HTTP/1.1", "Host: " + host + "\r\n");
                    Assert.assertTrue(host + path + response, response.contains("200 OK"));
                    Assert.assertTrue(response.contains("reached " + path));
                }
            }
            Assert.assertEquals(paths.length * hosts.length, harness.reached.get());
        }
    }

    @Test
    public void foreignHostsNeverReachStaticOrRestHandlers() throws Exception {
        try ( Harness harness = new Harness() ) {
            for ( String path : new String[] {"/", "/rest/init", "/rest/program/import"} ) {
                String response = harness.request("GET " + path + " HTTP/1.1", "Host: external.example:1999\r\n");
                Assert.assertTrue(response, response.contains("403 Forbidden"));
                Assert.assertTrue(response.contains("Cache-Control: no-store"));
                Assert.assertFalse(response.contains("external.example"));
            }
            Assert.assertEquals(0, harness.reached.get());
            // A rejected request must not break subsequent normal local requests.
            Assert.assertTrue(harness.request("GET / HTTP/1.1", "Host: localhost:1999\r\n").contains("200 OK"));
            Assert.assertEquals(1, harness.reached.get());
        }
    }

    @Test
    public void missingDuplicateAndMalformedHostsAreRejectedBeforeDispatch() throws Exception {
        try ( Harness harness = new Harness() ) {
            String[] headers = {"", "Host: localhost\r\nHost: external.example\r\n", "Host: localhost\r\nHost: localhost\r\n",
                "Host: localhost, external.example\r\n", "Host: localhost:abc\r\n", "Host: user@localhost\r\n"};
            for ( String header : headers ) {
                String response = harness.request("GET / HTTP/1.1", header);
                // Jetty may reject invalid HTTP before the guard is invoked.
                Assert.assertTrue(response, response.startsWith("HTTP/1.1 400 ") || response.startsWith("HTTP/1.1 403 "));
            }
            Assert.assertTrue(harness.request("GET / HTTP/1.0", "").contains("403 Forbidden"));
            Assert.assertEquals(0, harness.reached.get());
        }
    }

    @Test
    public void absoluteRequestTargetsCannotHideAForeignAuthority() throws Exception {
        try ( Harness harness = new Harness() ) {
            String response = harness.request("GET http://external.example/rest/init HTTP/1.1", "Host: localhost:1999\r\n");
            Assert.assertTrue(response, response.startsWith("HTTP/1.1 400 ") || response.startsWith("HTTP/1.1 403 "));
            Assert.assertEquals(0, harness.reached.get());
            Assert.assertTrue(harness.request("GET http://localhost:1999/ HTTP/1.1", "Host: localhost:1999\r\n").contains("200 OK"));
        }
    }

    @Test
    public void forwardedHeadersCannotAuthorizeAForeignHost() throws Exception {
        try ( Harness harness = new Harness() ) {
            String response = harness.request("GET / HTTP/1.1", "Host: external.example\r\nX-Forwarded-Host: localhost\r\n"
                + "Forwarded: host=localhost;for=127.0.0.1\r\n");
            Assert.assertTrue(response, response.contains("403 Forbidden"));
            Assert.assertEquals(0, harness.reached.get());
        }
    }

    private static final class Harness implements AutoCloseable {
        private final Server server = new Server();
        private final LocalConnector connector = new LocalConnector(this.server);
        private final AtomicInteger reached = new AtomicInteger();

        private Harness() throws Exception {
            this.server.addConnector(this.connector);
            this.server.setHandler(new LoopbackHostHandler(new AbstractHandler() {
                @Override
                public void handle(String target, Request baseRequest, HttpServletRequest request, HttpServletResponse response) throws IOException {
                    reached.incrementAndGet();
                    baseRequest.setHandled(true);
                    response.setStatus(200);
                    response.getWriter().write("reached " + target);
                }
            }));
            this.server.start();
        }

        private String request(String requestLine, String headers) throws Exception {
            return this.connector.getResponse(requestLine + "\r\n" + headers + "Connection: close\r\n\r\n");
        }

        @Override
        public void close() throws Exception {
            this.server.stop();
            this.server.join();
        }
    }
}
