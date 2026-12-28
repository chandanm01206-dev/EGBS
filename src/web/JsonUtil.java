package web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import model.Consumer;
import model.ElectricityBill;
import service.BillManager;

/**
 * Zero-dependency JSON parser and serializer for the EBGS HTTP REST API.
 */
public final class JsonUtil {
    private JsonUtil() {
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\b':
                    sb.append("\\b");
                    break;
                case '\f':
                    sb.append("\\f");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    public static String quote(String value) {
        return value == null ? "null" : "\"" + escape(value) + "\"";
    }

    public static String formatMoney(double amount) {
        return String.format(Locale.ROOT, "%.2f", amount);
    }

    public static String errorJson(String message) {
        return "{\"error\":" + quote(message) + "}";
    }

    public static String billToJson(ElectricityBill bill) {
        Consumer c = bill.getConsumer();
        Integer units = bill.getUnitsConsumed();
        Double billAmount = bill.getBillAmount();
        double fixedCharge = bill.getFixedCharge();
        double[] rates = bill.getSlabRates();

        String status;
        if (billAmount != null) {
            status = "BILLED";
        } else if (units != null) {
            status = "PENDING_BILL";
        } else {
            status = "NO_USAGE";
        }

        boolean highConsumption = units != null && units > 300;

        StringBuilder sb = new StringBuilder(512);
        sb.append('{');
        sb.append("\"id\":").append(c.getId());
        sb.append(",\"name\":").append(quote(c.getName()));
        sb.append(",\"meterNumber\":").append(quote(c.getMeterNumber()));
        sb.append(",\"consumerType\":").append(quote(c.getConsumerType().name()));
        sb.append(",\"unitsConsumed\":").append(units == null ? "null" : units);
        sb.append(",\"fixedCharge\":").append(formatMoney(fixedCharge));
        sb.append(",\"energyCharge\":").append(
            (units != null && billAmount != null) ? formatMoney(billAmount - fixedCharge) : "null"
        );
        sb.append(",\"billAmount\":").append(billAmount == null ? "null" : formatMoney(billAmount));
        sb.append(",\"status\":").append(quote(status));
        sb.append(",\"highConsumption\":").append(highConsumption);
        sb.append(",\"updatedAt\":").append(quote(bill.getUpdatedAt()));
        sb.append(",\"calculatedAt\":").append(quote(bill.getCalculatedAt()));
        sb.append(",\"slabRates\":[").append(formatMoney(rates[0])).append(',')
            .append(formatMoney(rates[1])).append(',')
            .append(formatMoney(rates[2])).append(']');

        if (units != null) {
            int u = units;
            int s1Units = Math.min(u, 100);
            int s2Units = Math.max(0, Math.min(u, 300) - 100);
            int s3Units = Math.max(0, u - 300);

            sb.append(",\"slabBreakdown\":[");
            appendSlab(sb, "0 - 100 units", s1Units, rates[0]);
            sb.append(',');
            appendSlab(sb, "101 - 300 units", s2Units, rates[1]);
            sb.append(',');
            appendSlab(sb, "Above 300 units", s3Units, rates[2]);
            sb.append(']');
        } else {
            sb.append(",\"slabBreakdown\":null");
        }

        sb.append('}');
        return sb.toString();
    }

    private static void appendSlab(StringBuilder sb, String label, int slabUnits, double rate) {
        sb.append('{');
        sb.append("\"label\":").append(quote(label));
        sb.append(",\"units\":").append(slabUnits);
        sb.append(",\"rate\":").append(formatMoney(rate));
        sb.append(",\"amount\":").append(formatMoney(slabUnits * rate));
        sb.append('}');
    }

    public static String billListToJson(List<ElectricityBill> bills) {
        StringBuilder sb = new StringBuilder(bills.size() * 256 + 16);
        sb.append('[');
        for (int i = 0; i < bills.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(billToJson(bills.get(i)));
        }
        sb.append(']');
        return sb.toString();
    }

    public static String summaryReportToJson(BillManager.SummaryReport report) {
        StringBuilder sb = new StringBuilder(1024);
        sb.append('{');
        sb.append("\"totalConsumers\":").append(report.getTotalConsumers());
        sb.append(",\"billedConsumers\":").append(report.getBilledConsumers());
        sb.append(",\"pendingConsumers\":").append(report.getPendingConsumers());
        sb.append(",\"highConsumptionCount\":").append(report.getHighConsumptionCount());
        sb.append(",\"totalUnits\":").append(report.getTotalUnits());
        sb.append(",\"grandTotal\":").append(formatMoney(report.getGrandTotal()));
        sb.append(",\"bills\":").append(billListToJson(report.getBills()));
        sb.append('}');
        return sb.toString();
    }

    public static Map<String, Object> parseObject(String json) {
        if (json == null || json.trim().isEmpty()) {
            throw new IllegalArgumentException("Request body cannot be empty.");
        }
        Parser parser = new Parser(json);
        Map<String, Object> result = parser.parseRootObject();
        parser.expectEnd();
        return result;
    }

    public static String getString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) {
            return null;
        }
        if (val instanceof String) {
            return (String) val;
        }
        throw new IllegalArgumentException("Field '" + key + "' must be a string.");
    }

    public static Integer getOptionalInt(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) {
            return null;
        }
        if (val instanceof Number) {
            double d = ((Number) val).doubleValue();
            if (d != Math.rint(d) || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
                throw new IllegalArgumentException("Field '" + key + "' must be a whole integer.");
            }
            return (int) d;
        }
        if (val instanceof String) {
            String trimmed = ((String) val).trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            try {
                return Integer.parseInt(trimmed);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Field '" + key + "' must be a valid integer.");
            }
        }
        throw new IllegalArgumentException("Field '" + key + "' must be a valid integer.");
    }

    public static int getRequiredInt(Map<String, Object> map, String key) {
        Integer value = getOptionalInt(map, key);
        if (value == null) {
            throw new IllegalArgumentException("Field '" + key + "' is required.");
        }
        return value;
    }

    private static final class Parser {
        private final String input;
        private int pos;

        Parser(String input) {
            this.input = input;
            this.pos = 0;
        }

        Map<String, Object> parseRootObject() {
            skipWhitespace();
            if (peek() != '{') {
                throw new IllegalArgumentException("Expected JSON object starting with '{'.");
            }
            pos++;
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek() == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (peek() != '"') {
                    throw new IllegalArgumentException("Expected JSON string key at position " + pos + ".");
                }
                String key = parseString();
                skipWhitespace();
                if (peek() != ':') {
                    throw new IllegalArgumentException("Expected ':' after key '" + key + "'.");
                }
                pos++;
                Object value = parseValue();
                map.put(key, value);

                skipWhitespace();
                char next = peek();
                if (next == ',') {
                    pos++;
                } else if (next == '}') {
                    pos++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' at position " + pos + ".");
                }
            }
            return map;
        }

        private Object parseValue() {
            skipWhitespace();
            char ch = peek();
            if (ch == '"') {
                return parseString();
            }
            if (ch == 'n') {
                expectLiteral("null");
                return null;
            }
            if (ch == 't') {
                expectLiteral("true");
                return Boolean.TRUE;
            }
            if (ch == 'f') {
                expectLiteral("false");
                return Boolean.FALSE;
            }
            if (ch == '-' || (ch >= '0' && ch <= '9')) {
                return parseNumber();
            }
            throw new IllegalArgumentException("Unsupported or invalid JSON value at position " + pos + ".");
        }

        private String parseString() {
            if (peek() != '"') {
                throw new IllegalArgumentException("Expected '\"' at position " + pos + ".");
            }
            pos++;
            StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                char c = input.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= input.length()) {
                        throw new IllegalArgumentException("Unterminated escape sequence.");
                    }
                    char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"':
                        case '\\':
                        case '/':
                            sb.append(esc);
                            break;
                        case 'b':
                            sb.append('\b');
                            break;
                        case 'f':
                            sb.append('\f');
                            break;
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case 'u':
                            if (pos + 4 > input.length()) {
                                throw new IllegalArgumentException("Invalid unicode escape.");
                            }
                            String hex = input.substring(pos, pos + 4);
                            pos += 4;
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException e) {
                                throw new IllegalArgumentException("Invalid unicode hex '" + hex + "'.");
                            }
                            break;
                        default:
                            throw new IllegalArgumentException("Invalid escape '\\" + esc + "'.");
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string.");
        }

        private Number parseNumber() {
            int start = pos;
            if (peek() == '-') {
                pos++;
            }
            boolean hasDigits = false;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
                hasDigits = true;
            }
            if (!hasDigits) {
                throw new IllegalArgumentException("Invalid number at position " + start + ".");
            }
            boolean isDecimal = false;
            if (pos < input.length() && input.charAt(pos) == '.') {
                isDecimal = true;
                pos++;
                boolean fracDigits = false;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                    fracDigits = true;
                }
                if (!fracDigits) {
                    throw new IllegalArgumentException("Invalid decimal number at position " + start + ".");
                }
            }
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                isDecimal = true;
                pos++;
                if (pos < input.length() && (input.charAt(pos) == '+' || input.charAt(pos) == '-')) {
                    pos++;
                }
                boolean expDigits = false;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                    expDigits = true;
                }
                if (!expDigits) {
                    throw new IllegalArgumentException("Invalid exponent at position " + start + ".");
                }
            }
            String numStr = input.substring(start, pos);
            try {
                return isDecimal ? Double.parseDouble(numStr) : Long.parseLong(numStr);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("Invalid number '" + numStr + "'.");
            }
        }

        private void expectLiteral(String literal) {
            if (!input.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Expected '" + literal + "' at position " + pos + ".");
            }
            pos += literal.length();
        }

        private void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
        }

        private char peek() {
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON input.");
            }
            return input.charAt(pos);
        }

        void expectEnd() {
            skipWhitespace();
            if (pos < input.length()) {
                throw new IllegalArgumentException("Unexpected trailing characters at position " + pos + ".");
            }
        }
    }
}
