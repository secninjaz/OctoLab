package com.gl4a.utils;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * A small local HTTP/1.1 server for the tests that talk to a real server through OkHttp, with
 * the part of the JDK's com.sun.net.httpserver API they use. The unit tests compile against
 * android.jar under Gradle, which has no com.sun.net.httpserver, so the tests use this one
 * instead (#389). Each answer closes its connection ("Connection: close").
 */
final class LocalHttpServer {
    /** Answers one request, as com.sun.net.httpserver.HttpHandler. */
    interface Handler {
        void handle(Exchange exchange) throws IOException;
    }

    /** Header names in any case, as com.sun.net.httpserver.Headers. */
    static final class Headers {
        private final Map<String, List<String>> mValues = new LinkedHashMap<>();

        private static String key(String name) {
            return name.toLowerCase(Locale.US);
        }

        String getFirst(String name) {
            List<String> values = mValues.get(key(name));
            return values == null || values.isEmpty() ? null : values.get(0);
        }

        void add(String name, String value) {
            mValues.computeIfAbsent(key(name), k -> new ArrayList<>()).add(value);
        }

        void set(String name, String value) {
            List<String> values = new ArrayList<>();
            values.add(value);
            mValues.put(key(name), values);
        }

        Set<Map.Entry<String, List<String>>> entrySet() {
            return mValues.entrySet();
        }
    }

    /** One request and its answer, as com.sun.net.httpserver.HttpExchange. */
    static final class Exchange {
        private final Socket mSocket;
        private final URI mUri;
        private final Headers mRequestHeaders;
        private final Headers mResponseHeaders = new Headers();
        private OutputStream mBody;
        private boolean mClosed;

        Exchange(Socket socket, URI uri, Headers requestHeaders) {
            mSocket = socket;
            mUri = uri;
            mRequestHeaders = requestHeaders;
        }

        URI getRequestURI() {
            return mUri;
        }

        Headers getRequestHeaders() {
            return mRequestHeaders;
        }

        Headers getResponseHeaders() {
            return mResponseHeaders;
        }

        /**
         * Sends the status line and headers. As the JDK's: {@code length} -1 for no body, else
         * the body's length (0 here: a body that ends when the connection closes).
         */
        void sendResponseHeaders(int code, long length) throws IOException {
            StringBuilder head = new StringBuilder("HTTP/1.1 ").append(code).append(" Status\r\n");
            for (Map.Entry<String, List<String>> header : mResponseHeaders.entrySet()) {
                for (String value : header.getValue()) {
                    head.append(header.getKey()).append(": ").append(value).append("\r\n");
                }
            }
            if (length > 0) {
                head.append("content-length: ").append(length).append("\r\n");
            } else if (length < 0 && code != 304 && code != 204) {
                head.append("content-length: 0\r\n");
            }
            head.append("connection: close\r\n\r\n");
            mBody = mSocket.getOutputStream();
            mBody.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            mBody.flush();
        }

        OutputStream getResponseBody() {
            return new OutputStream() {
                @Override
                public void write(int b) throws IOException {
                    mBody.write(b);
                }

                @Override
                public void write(byte[] b, int off, int len) throws IOException {
                    mBody.write(b, off, len);
                }

                @Override
                public void flush() throws IOException {
                    mBody.flush();
                }

                @Override
                public void close() {
                    Exchange.this.close();
                }
            };
        }

        void close() {
            if (mClosed) return;
            mClosed = true;
            try {
                if (mBody != null) mBody.flush();
            } catch (IOException ignored) {
                // the client went away
            }
            try {
                mSocket.close();
            } catch (IOException ignored) {
                // closed already
            }
        }
    }

    private final ServerSocket mSocket;
    private final Map<String, Handler> mHandlers = new ConcurrentHashMap<>();
    private final Set<Socket> mOpen = ConcurrentHashMap.newKeySet();
    private Executor mExecutor;

    private LocalHttpServer(InetSocketAddress address) throws IOException {
        mSocket = new ServerSocket();
        mSocket.bind(address);
    }

    /** As HttpServer.create; the backlog is ignored. */
    static LocalHttpServer create(InetSocketAddress address, int backlog) throws IOException {
        return new LocalHttpServer(address);
    }

    InetSocketAddress getAddress() {
        return new InetSocketAddress(mSocket.getInetAddress(), mSocket.getLocalPort());
    }

    /** As the JDK's: the handler of the longest path that the request's path starts with. */
    void createContext(String path, Handler handler) {
        mHandlers.put(path, handler);
    }

    void setExecutor(Executor executor) {
        mExecutor = executor;
    }

    void start() {
        Thread acceptor = new Thread(() -> {
            while (!mSocket.isClosed()) {
                Socket socket;
                try {
                    socket = mSocket.accept();
                } catch (IOException e) {
                    return;
                }
                mOpen.add(socket);
                Runnable answer = () -> answer(socket);
                if (mExecutor != null) {
                    mExecutor.execute(answer);
                } else {
                    Thread thread = new Thread(answer, "LocalHttpServer answer");
                    thread.setDaemon(true);
                    thread.start();
                }
            }
        }, "LocalHttpServer");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    /** Stops at once, closing the connections still open. */
    void stop(int delaySeconds) {
        try {
            mSocket.close();
        } catch (IOException ignored) {
            // closed already
        }
        for (Socket socket : mOpen) {
            try {
                socket.close();
            } catch (IOException ignored) {
                // closed already
            }
        }
    }

    private void answer(Socket socket) {
        try {
            InputStream in = new BufferedInputStream(socket.getInputStream());
            String requestLine = readLine(in);
            if (requestLine == null || requestLine.isEmpty()) return;
            String[] parts = requestLine.split(" ");
            if (parts.length < 2) return;
            Headers headers = new Headers();
            for (String line = readLine(in); line != null && !line.isEmpty();
                    line = readLine(in)) {
                int colon = line.indexOf(':');
                if (colon > 0) {
                    headers.add(line.substring(0, colon).trim(),
                            line.substring(colon + 1).trim());
                }
            }
            URI uri = URI.create(parts[1]);
            Handler handler = handlerFor(uri.getPath());
            Exchange exchange = new Exchange(socket, uri, headers);
            if (handler == null) {
                exchange.sendResponseHeaders(404, -1);
            } else {
                handler.handle(exchange);
            }
            exchange.close();
        } catch (SocketException e) {
            // closed by the client or by stop()
        } catch (IOException e) {
            // the client went away
        } finally {
            mOpen.remove(socket);
            try {
                socket.close();
            } catch (IOException ignored) {
                // closed already
            }
        }
    }

    private Handler handlerFor(String path) {
        String best = null;
        for (String prefix : mHandlers.keySet()) {
            if (path.startsWith(prefix) && (best == null || prefix.length() > best.length())) {
                best = prefix;
            }
        }
        return best != null ? mHandlers.get(best) : null;
    }

    /** One line of the request's head, without its CR LF; null at the end of the stream. */
    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') line.write(c);
        }
        if (c == -1 && line.size() == 0) return null;
        return line.toString(StandardCharsets.ISO_8859_1.name());
    }
}
