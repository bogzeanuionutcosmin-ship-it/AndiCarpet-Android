package org.shiva.geckoprobe;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A first-party cookie login, containing no real account or credentials. */
final class FixtureServer implements AutoCloseable {
    private final ServerSocket server;
    private final ExecutorService executor = Executors.newCachedThreadPool();

    FixtureServer() throws IOException {
        server = new ServerSocket(18080, 16, InetAddress.getByName("127.0.0.1"));
        executor.execute(() -> {
            while (!server.isClosed()) {
                try {
                    Socket socket = server.accept();
                    executor.execute(() -> serve(socket));
                } catch (IOException e) {
                    if (!server.isClosed()) throw new IllegalStateException(e);
                }
            }
        });
    }

    private void serve(Socket socket) {
        try (Socket client = socket) {
            client.setSoTimeout(5000);
            BufferedReader reader = new BufferedReader(new InputStreamReader(
                client.getInputStream(), StandardCharsets.US_ASCII));
            String request = reader.readLine();
            if (request == null) return;
            String[] parts = request.split(" ");
            if (parts.length < 2) return;
            String path = parts[1];
            boolean signedIn = false;
            String line;
            while ((line = reader.readLine()) != null && !line.isEmpty()) {
                if (line.regionMatches(true, 0, "Cookie:", 0, 7)) {
                    for (String cookie : line.substring(7).split(";")) {
                        if ("shiva_probe=fixture".equals(cookie.trim())) signedIn = true;
                    }
                }
            }
            String status = "200 OK";
            String headers = "";
            String body;
            switch (path) {
                case "/login":
                    status = "302 Found";
                    headers = "Location: /account\r\n" +
                        "Set-Cookie: shiva_probe=fixture; Path=/; Max-Age=3600; HttpOnly; SameSite=Lax\r\n";
                    body = "";
                    break;
                case "/account":
                    body = "<!doctype html><title>" + (signedIn ? "SIGNED_IN" : "SIGNED_OUT") +
                        "</title><p>Controlled first-party account fixture</p>";
                    break;
                case "/media":
                    body = "<!doctype html><title>MEDIA</title>" +
                        "<video controls preload='none'>" +
                        "<source data-height='480'><source data-height='2160'></video>";
                    break;
                default:
                    status = "404 Not Found";
                    body = "Fixture route not found";
            }
            byte[] content = body.getBytes(StandardCharsets.UTF_8);
            OutputStream out = client.getOutputStream();
            out.write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Cache-Control: no-store\r\nConnection: close\r\n" + headers +
                "Content-Length: " + content.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(content);
            out.flush();
        } catch (IOException ignored) {
            // The browser may cancel a request during navigation.
        }
    }

    @Override public void close() throws IOException {
        server.close();
        executor.shutdownNow();
    }
}
