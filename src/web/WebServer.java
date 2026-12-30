package web;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import exception.InvalidUnitException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.Executors;
import model.ConsumerType;
import model.ElectricityBill;
import service.BillManager;

/**
 * Embedded HTTP server exposing the EBGS REST API and static web interface.
 * Uses JDK's built-in HttpServer and shares the SQLite-backed BillManager.
 */
public class WebServer {
    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8080;

    private final BillManager billManager;
    private final Path webRoot;
    private final HttpServer server;
    private final String host;
    private final int port;

    public WebServer(int port, BillManager billManager) throws IOException {
        this(resolveHost(null), port, billManager);
    }

    public WebServer(String host, int port, BillManager billManager) throws IOException {
        this.host = host;
        this.port = port;
        this.billManager = billManager;
        this.webRoot = resolveWebRoot();
        this.server = HttpServer.create(new InetSocketAddress(host, port), 0);
        this.server.setExecutor(Executors.newFixedThreadPool(8));
        registerRoutes();
    }

    public static void main(String[] args) {
        String host = resolveHost(args);
        int port = resolvePort(args);
        BillManager manager = new BillManager();
        try {
            WebServer webServer = new WebServer(host, port, manager);
            webServer.start();
            System.out.println("===================================================");
            System.out.println("   ELECTRICITY BILL GENERATION SYSTEM (EBGS) WEB");
            System.out.println("===================================================");
            System.out.println("Bind Addr  : " + host + ":" + port);
            System.out.println("Web UI URL : http://localhost:" + port);
            System.out.println("SQLite DB  : " + manager.getDatabaseManager().getDbPath());
            System.out.println("Web Root   : " + webServer.webRoot.toAbsolutePath());
            System.out.println("Press Ctrl+C to stop the server.");

            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                System.out.println("\nShutting down EBGS Web Server...");
                webServer.stop(0);
            }));
        } catch (IOException e) {
            System.err.println("Failed to start EBGS Web Server on " + host + ":" + port + ": " + e.getMessage());
            System.exit(1);
        }
    }

    public static String resolveHost(String[] args) {
        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--host=")) {
                    String val = arg.substring("--host=".length()).trim();
                    if (!val.isEmpty()) {
                        return val;
                    }
                }
            }
        }
        String prop = System.getProperty("ebgs.host");
        if (prop != null && !prop.trim().isEmpty()) {
            return prop.trim();
        }
        String env = System.getenv("EBGS_HOST");
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        String paasPort = System.getenv("PORT");
        if ((paasPort != null && !paasPort.trim().isEmpty()) || Files.exists(Paths.get("/.dockerenv"))) {
            return "0.0.0.0";
        }
        return DEFAULT_HOST;
    }

    public static int resolvePort(String[] args) {
        if (args != null) {
            for (String arg : args) {
                if (arg.startsWith("--port=")) {
                    return parsePort(arg.substring("--port=".length()));
                }
            }
        }
        String prop = System.getProperty("ebgs.port");
        if (prop != null && !prop.trim().isEmpty()) {
            return parsePort(prop.trim());
        }
        String ebgsPort = System.getenv("EBGS_PORT");
        if (ebgsPort != null && !ebgsPort.trim().isEmpty()) {
            return parsePort(ebgsPort.trim());
        }
        String paasPort = System.getenv("PORT");
        if (paasPort != null && !paasPort.trim().isEmpty()) {
            return parsePort(paasPort.trim());
        }
        return DEFAULT_PORT;
    }

    private static int parsePort(String raw) {
        try {
            int p = Integer.parseInt(raw);
            if (p < 1 || p > 65535) {
                throw new IllegalArgumentException("Port out of range: " + raw);
            }
            return p;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid port number: " + raw, e);
        }
    }

    private static Path resolveWebRoot() {
        Path direct = Paths.get("web").toAbsolutePath().normalize();
        if (Files.isDirectory(direct)) {
            return direct;
        }
        Path nested = Paths.get("EGBS - Copy", "web").toAbsolutePath().normalize();
        if (Files.isDirectory(nested)) {
            return nested;
        }
        return direct;
    }

    public void start() {
        server.start();
    }

    public void stop(int delaySeconds) {
        server.stop(delaySeconds);
    }

    public int getPort() {
        return port;
    }

    public String getHost() {
        return host;
    }

    private void registerRoutes() {
        server.createContext("/api", this::handleApi);
        server.createContext("/", this::handleStatic);
    }

    private void handleApi(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        if ("OPTIONS".equals(method)) {
            addCorsHeaders(exchange.getResponseHeaders());
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
            return;
        }

        String path = exchange.getRequestURI().getPath();
        Map<String, String> queryParams = parseQueryParams(exchange.getRequestURI().getRawQuery());

        try {
            if ("/api/health".equals(path) && "GET".equals(method)) {
                boolean dbHealthy = billManager.getDatabaseManager().isHealthy();
                int count = billManager.getAllBills().size();
                String statusText = dbHealthy ? "ok" : "error";
                String json = "{\"status\":" + JsonUtil.quote(statusText)
                    + ",\"database\":\"sqlite\",\"dbHealthy\":"
                    + dbHealthy + ",\"dbPath\":"
                    + JsonUtil.quote(billManager.getDatabaseManager().getDbPath())
                    + ",\"consumerCount\":" + count + "}";
                sendJson(exchange, dbHealthy ? 200 : 503, json);
                return;
            }

            if ("/api/consumers".equals(path)) {
                if ("GET".equals(method)) {
                    handleListConsumers(exchange, queryParams);
                    return;
                }
                if ("POST".equals(method)) {
                    handleCreateConsumer(exchange);
                    return;
                }
            }

            if ("/api/high-consumption".equals(path) && "GET".equals(method)) {
                List<ElectricityBill> high = billManager.getHighConsumptionBills();
                sendJson(exchange, 200, JsonUtil.billListToJson(high));
                return;
            }

            if ("/api/report".equals(path) && "GET".equals(method)) {
                BillManager.SummaryReport report = billManager.generateSummaryReportData(false);
                sendJson(exchange, 200, JsonUtil.summaryReportToJson(report));
                return;
            }

            if ("/api/report/generate".equals(path) && "POST".equals(method)) {
                BillManager.SummaryReport report = billManager.generateSummaryReportData(true);
                sendJson(exchange, 200, JsonUtil.summaryReportToJson(report));
                return;
            }

            if ("/api/seed".equals(path) && "POST".equals(method)) {
                int created = billManager.seedSampleConsumers();
                BillManager.SummaryReport report = billManager.generateSummaryReportData(false);
                String json = "{\"created\":" + created + ",\"report\":"
                    + JsonUtil.summaryReportToJson(report) + "}";
                sendJson(exchange, 200, json);
                return;
            }

            if (path.startsWith("/api/consumers/")) {
                String remainder = path.substring("/api/consumers/".length());
                String[] parts = remainder.split("/");
                if (parts.length == 1 && !parts[0].isEmpty()) {
                    int id = parseConsumerId(parts[0]);
                    if ("GET".equals(method)) {
                        ElectricityBill bill = billManager.getBillByConsumerId(id);
                        if (bill == null) {
                            throw new NoSuchElementException("Consumer with ID " + id + " not found.");
                        }
                        sendJson(exchange, 200, JsonUtil.billToJson(bill));
                        return;
                    }
                    if ("PUT".equals(method)) {
                        handleUpdateConsumer(exchange, id);
                        return;
                    }
                    if ("DELETE".equals(method)) {
                        billManager.deleteConsumer(id);
                        sendJson(exchange, 200, "{\"deleted\":true,\"id\":" + id + "}");
                        return;
                    }
                } else if (parts.length == 2 && !parts[0].isEmpty()) {
                    int id = parseConsumerId(parts[0]);
                    String action = parts[1];
                    if ("usage".equals(action) && ("POST".equals(method) || "PUT".equals(method))) {
                        handleRecordUsage(exchange, id);
                        return;
                    }
                    if ("calculate".equals(action) && "POST".equals(method)) {
                        ElectricityBill calculated = billManager.calculateIndividualBill(id);
                        sendJson(exchange, 200, JsonUtil.billToJson(calculated));
                        return;
                    }
                }
            }

            sendJson(exchange, 404, JsonUtil.errorJson("Endpoint not found: " + method + " " + path));
        } catch (IllegalArgumentException | InvalidUnitException e) {
            sendJson(exchange, 400, JsonUtil.errorJson(e.getMessage()));
        } catch (NoSuchElementException e) {
            sendJson(exchange, 404, JsonUtil.errorJson(e.getMessage()));
        } catch (IllegalStateException e) {
            sendJson(exchange, 409, JsonUtil.errorJson(e.getMessage()));
        } catch (Exception e) {
            sendJson(exchange, 500, JsonUtil.errorJson("Internal server error: " + e.getMessage()));
        }
    }

    private void handleListConsumers(HttpExchange exchange, Map<String, String> queryParams) throws IOException {
        String q = queryParams.get("q");
        String typeParam = queryParams.get("type");
        ConsumerType typeFilter = null;
        if (typeParam != null && !typeParam.trim().isEmpty() && !"ALL".equalsIgnoreCase(typeParam.trim())) {
            typeFilter = parseConsumerType(typeParam);
        }
        boolean highOnly = "true".equalsIgnoreCase(queryParams.get("highConsumption"));
        List<ElectricityBill> bills = billManager.searchBills(q, typeFilter, highOnly);
        sendJson(exchange, 200, JsonUtil.billListToJson(bills));
    }

    private void handleCreateConsumer(HttpExchange exchange) throws IOException {
        Map<String, Object> body = JsonUtil.parseObject(readRequestBody(exchange));
        Integer requestedId = JsonUtil.getOptionalInt(body, "id");
        String name = JsonUtil.getString(body, "name");
        String meterNumber = JsonUtil.getString(body, "meterNumber");
        ConsumerType type = parseConsumerType(JsonUtil.getString(body, "consumerType"));

        ElectricityBill created = billManager.createConsumer(requestedId, name, meterNumber, type);
        sendJson(exchange, 201, JsonUtil.billToJson(created));
    }

    private void handleUpdateConsumer(HttpExchange exchange, int id) throws IOException {
        Map<String, Object> body = JsonUtil.parseObject(readRequestBody(exchange));
        String name = JsonUtil.getString(body, "name");
        String meterNumber = JsonUtil.getString(body, "meterNumber");
        ConsumerType type = parseConsumerType(JsonUtil.getString(body, "consumerType"));

        ElectricityBill updated = billManager.updateConsumer(id, name, meterNumber, type);
        sendJson(exchange, 200, JsonUtil.billToJson(updated));
    }

    private void handleRecordUsage(HttpExchange exchange, int id) throws IOException, InvalidUnitException {
        Map<String, Object> body = JsonUtil.parseObject(readRequestBody(exchange));
        int units = JsonUtil.getRequiredInt(body, "units");
        ElectricityBill updated = billManager.recordUsage(id, units);
        sendJson(exchange, 200, JsonUtil.billToJson(updated));
    }

    private ConsumerType parseConsumerType(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("Consumer type is required (DOMESTIC or COMMERCIAL).");
        }
        try {
            return ConsumerType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                "Invalid consumer type '" + raw + "'. Allowed values: DOMESTIC, COMMERCIAL."
            );
        }
    }

    private int parseConsumerId(String raw) {
        try {
            int id = Integer.parseInt(raw);
            if (id <= 0) {
                throw new IllegalArgumentException("Consumer ID must be a positive integer.");
            }
            return id;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid consumer ID '" + raw + "'.");
        }
    }

    private void handleStatic(HttpExchange exchange) throws IOException {
        String method = exchange.getRequestMethod().toUpperCase(Locale.ROOT);
        if (!"GET".equals(method) && !"HEAD".equals(method)) {
            sendText(exchange, 405, "Method Not Allowed", "text/plain; charset=utf-8");
            return;
        }

        String rawPath = exchange.getRequestURI().getPath();
        String relative = ("/".equals(rawPath) || rawPath.isEmpty()) ? "index.html" : rawPath.substring(1);

        Path target = webRoot.resolve(relative).normalize();
        if (!target.startsWith(webRoot) || !Files.exists(target) || Files.isDirectory(target)) {
            sendText(exchange, 404, "404 Not Found", "text/plain; charset=utf-8");
            return;
        }

        byte[] content = Files.readAllBytes(target);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", detectContentType(target.getFileName().toString()));
        headers.set("Cache-Control", "no-store");

        if ("HEAD".equals(method)) {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
            return;
        }

        exchange.sendResponseHeaders(200, content.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(content);
        }
    }

    private String detectContentType(String filename) {
        String lower = filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html")) {
            return "text/html; charset=utf-8";
        }
        if (lower.endsWith(".css")) {
            return "text/css; charset=utf-8";
        }
        if (lower.endsWith(".js")) {
            return "application/javascript; charset=utf-8";
        }
        if (lower.endsWith(".svg")) {
            return "image/svg+xml";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".json")) {
            return "application/json; charset=utf-8";
        }
        return "application/octet-stream";
    }

    private String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody();
             ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            int total = 0;
            int read;
            while ((read = is.read(chunk)) != -1) {
                total += read;
                if (total > 1_048_576) {
                    throw new IllegalArgumentException("Request body too large.");
                }
                buffer.write(chunk, 0, read);
            }
            return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private Map<String, String> parseQueryParams(String rawQuery) {
        Map<String, String> map = new HashMap<>();
        if (rawQuery == null || rawQuery.isEmpty()) {
            return map;
        }
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx >= 0) {
                String key = decodeUrl(pair.substring(0, idx));
                String value = decodeUrl(pair.substring(idx + 1));
                map.put(key, value);
            } else if (!pair.isEmpty()) {
                map.put(decodeUrl(pair), "");
            }
        }
        return map;
    }

    private String decodeUrl(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }

    private void addCorsHeaders(Headers headers) {
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type");
    }

    private void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        addCorsHeaders(headers);
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    private void sendText(HttpExchange exchange, int statusCode, String text, String contentType) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", contentType);
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
