package de.fhg.iais.roberta.main;

import java.io.IOException;
import java.util.Enumeration;

import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import org.eclipse.jetty.server.Handler;
import org.eclipse.jetty.server.Request;
import org.eclipse.jetty.server.handler.HandlerWrapper;

/** Enforce the local HTTP authority before either static resources or REST are reached. */
final class LoopbackHostHandler extends HandlerWrapper {
    LoopbackHostHandler(Handler handler) {
        setHandler(handler);
    }

    @Override
    public void handle(String target, Request baseRequest, HttpServletRequest request, HttpServletResponse response)
        throws IOException, ServletException {
        Enumeration<String> hosts = request.getHeaders("Host");
        String host = hosts.hasMoreElements() ? hosts.nextElement() : null;
        // Check the effective server name as well: an absolute-form request target
        // can carry its own authority independently of the Host header.
        if ( hosts.hasMoreElements() || !isAllowedAuthority(host) || !isAllowedServerName(request.getServerName()) ) {
            baseRequest.setHandled(true);
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("text/plain; charset=utf-8");
            response.setHeader("Cache-Control", "no-store");
            response.getWriter().write("CodeON accepts only local HTTP hosts.\n");
            return;
        }
        super.handle(target, baseRequest, request, response);
    }

    static boolean isAllowedAuthority(String authority) {
        if ( authority == null || authority.isEmpty() ) {
            return false;
        }
        String name;
        String suffix;
        if ( authority.startsWith("[::1]") ) {
            name = "[::1]";
            suffix = authority.substring(name.length());
        } else {
            int colon = authority.indexOf(':');
            name = colon < 0 ? authority : authority.substring(0, colon);
            suffix = colon < 0 ? "" : authority.substring(colon);
        }
        if ( !isAllowedServerName(name) ) {
            return false;
        }
        if ( suffix.isEmpty() ) {
            return true;
        }
        if ( suffix.charAt(0) != ':' || suffix.length() < 2 || suffix.length() > 6 ) {
            return false;
        }
        int port = 0;
        for ( int index = 1; index < suffix.length(); index++ ) {
            char digit = suffix.charAt(index);
            if ( digit < '0' || digit > '9' ) {
                return false;
            }
            port = port * 10 + digit - '0';
        }
        return port >= 1 && port <= 65535;
    }

    private static boolean isAllowedServerName(String name) {
        // Literal allowlist only; never resolve an untrusted name through DNS.
        return "localhost".equalsIgnoreCase(name) || "127.0.0.1".equals(name) || "[::1]".equals(name) || "::1".equals(name);
    }
}
