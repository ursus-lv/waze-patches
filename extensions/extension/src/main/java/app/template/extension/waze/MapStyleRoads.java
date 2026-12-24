package app.template.extension.waze;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads and changes the widths and exact colors of roads in Waze's map styles.
 *
 * Waze has steps for how far the map is zoomed out. A step only has the values that differ from
 * the step before it. The steps and widths are in one Lua script for all styles (the structure).
 * It takes the colors from the script of the style, which computes them from the named colors that
 * {@link MapStyleColors} reads.
 *
 * Values are passed in a map with keys such as "roads/street/20/width".
 */
final class MapStyleRoads {
    /** The section of the JSON file, and the first part of the keys. */
    static final String SECTION = "roads";

    private static final double MAX_WIDTH = 100;

    /** The names in the JSON file, which are those of the base colors, and Waze's names. */
    private static final Map<String, String> ROADS = new LinkedHashMap<>();
    private static final Map<String, String> FIELDS = new LinkedHashMap<>();

    static {
        ROADS.put("freeways", "Freeways");
        ROADS.put("primary", "Primary");
        ROADS.put("secondary", "Secondary");
        ROADS.put("highways", "Highways");
        ROADS.put("street", "Streets");
        ROADS.put("private", "Private");
        ROADS.put("trails4x4", "4X4 Trails");
        ROADS.put("alleys", "Alleys");
        // Waze also uses these values for exits.
        ROADS.put("ramps", "Ramps");
        ROADS.put("parking", "Parking");
        ROADS.put("railroads", "Railroads");
        ROADS.put("ferry", "Ferry");
        ROADS.put("pedestrian", "Pedestrian");
        ROADS.put("trails", "Trails");
        ROADS.put("walkway", "Walkway");

        FIELDS.put("width", "thickness");
        FIELDS.put("color", "color");
        FIELDS.put("outline_width", "border_width");
        FIELDS.put("outline_color", "border_color");
    }

    private static final Pattern COMMENT = Pattern.compile("--[^\\n]*");
    private static final Pattern STEP = Pattern.compile(
            "(?:MinZoom|(?:Last)?Zoom\\s*\\((\\d+)\\))\\s*\\{([^}]*)\\}");
    private static final Pattern COLOR_REFERENCE = Pattern.compile("Colors\\.(\\w+)\\.(\\w+)");
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:\\.\\d+)?");
    /** Such as "color.lighten(0.1,Palette.street)". The last part can be another call. */
    private static final Pattern CALL = Pattern.compile("color\\.(\\w+)\\((-?[\\d.]+),(.*)\\)");
    private static final Pattern LITERAL = Pattern.compile("rgba?\\(0x([0-9A-Fa-f]+)\\)");

    /** Uses the values that addTo puts in the script of a style. */
    private static final String STRUCTURE_ADDITION = "\n"
            + "for _, change in ipairs(MorpheRoads or {}) do\n"
            + "\tfor _, step in pairs(_categories[change[1]] or {}) do\n"
            + "\t\tif type(step) == \"table\" and step._zoomValue == change[2] then\n"
            + "\t\t\tstep[change[3]] = change[4]\n"
            + "\t\tend\n"
            + "\tend\n"
            + "end\n";

    private MapStyleRoads() {
    }

    static boolean isRoad(String key) {
        return key.startsWith(SECTION + "/");
    }

    static String key(String road, String step, String field) {
        return SECTION + "/" + road + "/" + step + "/" + field;
    }

    /** Returns the values that Waze uses with these named colors. */
    static Map<String, String> read(String style, String structure, Map<String, String> colors) {
        String plainStyle = COMMENT.matcher(style).replaceAll("");
        String plainStructure = COMMENT.matcher(structure).replaceAll("");
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, String> road : ROADS.entrySet()) {
            String start = "\nCategory(\"" + road.getValue() + "\")";
            Matcher step = STEP.matcher(between(plainStructure, start, "\n}"));
            while (step.find()) {
                String zoom = step.group(1) == null ? "0" : step.group(1);
                for (Map.Entry<String, String> field : FIELDS.entrySet()) {
                    Matcher value = Pattern.compile("\\b" + field.getValue() + "\\s*=\\s*([^,\\n]+)")
                            .matcher(step.group(2));
                    if (!value.find()) continue;
                    values.put(key(road.getKey(), zoom, field.getKey()),
                            value(value.group(1).trim(), plainStyle, colors));
                }
            }
        }
        if (values.isEmpty()) throw new IllegalArgumentException("Waze's map style has no roads");
        return values;
    }

    /** Returns the value as it is saved. Known are the values that Waze has. */
    static String check(String road, String step, String field, Object value, Map<String, String> known) {
        String name = road + " " + step + " " + field;
        if (!ROADS.containsKey(road)) {
            throw new IllegalArgumentException("Waze has no road type \"" + road + "\"");
        }
        boolean hasStep = false;
        for (String knownField : FIELDS.keySet()) {
            hasStep |= known.containsKey(key(road, step, knownField));
        }
        if (!hasStep) {
            throw new IllegalArgumentException("\"" + road + "\" has no zoom step \"" + step + "\"");
        }
        if (!FIELDS.containsKey(field)) {
            throw new IllegalArgumentException("\"" + name + "\" is not known. Use "
                    + String.join(", ", FIELDS.keySet()));
        }
        if (field.endsWith("color")) return MapStyleColors.check(name, value);
        double number = value instanceof Number ? ((Number) value).doubleValue() : -1;
        if (!(number >= 0 && number <= MAX_WIDTH)) {
            throw new IllegalArgumentException("\"" + name + "\" has to be a number from 0 to 100, not "
                    + value);
        }
        return number(String.format(Locale.ROOT, "%.2f", number));
    }

    /** Returns the script of a style with the changed values, for the changed structure. */
    static String addTo(String style, Map<String, String> changes) {
        StringBuilder script = new StringBuilder();
        for (Map.Entry<String, String> change : changes.entrySet()) {
            if (!isRoad(change.getKey())) continue;
            String[] key = change.getKey().split("/");
            String category = ROADS.get(key[1]);
            String field = FIELDS.get(key[3]);
            if (category == null || field == null) continue;
            String value = change.getValue();
            // Checked again, because this text becomes part of a script.
            if (key[3].endsWith("color")) {
                String digits = MapStyleColors.check(change.getKey(), value).substring(1);
                value = (digits.length() == 8 ? "rgba" : "rgb") + "(0x" + digits + ")";
            } else if (!NUMBER.matcher(value).matches()) {
                throw new IllegalArgumentException(change.getKey() + " is not a number");
            }
            script.append("\t{\"").append(category).append("\", ").append(Integer.parseInt(key[2]))
                    .append(", \"").append(field).append("\", ").append(value).append("},\n");
        }
        return script.length() == 0 ? style : style + "\nMorpheRoads = {\n" + script + "}\n";
    }

    static String changedStructure(String structure) {
        return structure + STRUCTURE_ADDITION;
    }

    private static String value(String value, String style, Map<String, String> colors) {
        if (NUMBER.matcher(value).matches()) return number(value);
        Matcher reference = COLOR_REFERENCE.matcher(value);
        if (!reference.matches()) throw new IllegalArgumentException("Unknown road value " + value);
        String table = style.substring(style.indexOf("\nColors = {"));
        Matcher section = Pattern.compile("\\n\\s*" + reference.group(1) + "\\s*=\\s*\\{([^}]*)\\}")
                .matcher(table);
        if (!section.find()) throw new IllegalArgumentException("Waze has no color " + value);
        Matcher color = Pattern.compile("\\b" + reference.group(2) + "\\s*=\\s*([^\\n]+)")
                .matcher(section.group(1));
        if (!color.find()) throw new IllegalArgumentException("Waze has no color " + value);
        String expression = color.group(1).replaceAll("\\s", "");
        if (expression.endsWith(",")) expression = expression.substring(0, expression.length() - 1);
        return toText(compute(expression, colors));
    }

    private static String number(String value) {
        BigDecimal number = new BigDecimal(value);
        return number.signum() == 0 ? "0" : number.stripTrailingZeros().toPlainString();
    }

    private static String between(String text, String start, String end) {
        int from = text.indexOf(start);
        int to = from < 0 ? -1 : text.indexOf(end, from);
        if (to < 0) throw new IllegalArgumentException("Waze's map style has no" + start);
        return text.substring(from, to);
    }

    // region Colors, computed as in Waze's enviroment.lua

    /** Red, green, blue and alpha, from 0 to 255. */
    private static int[] compute(String expression, Map<String, String> colors) {
        if (expression.startsWith("Palette.")) {
            String color = colors.get(expression.substring("Palette.".length()));
            if (color == null) throw new IllegalArgumentException("Waze has no color " + expression);
            return fromDigits(color.substring(1));
        }
        Matcher literal = LITERAL.matcher(expression);
        if (literal.matches()) return fromDigits(literal.group(1));
        Matcher call = CALL.matcher(expression);
        if (!call.matches()) throw new IllegalArgumentException("Unknown color " + expression);

        int[] color = compute(call.group(3), colors);
        double amount = Double.parseDouble(call.group(2));
        double[] hsv = toHsv(color);
        switch (call.group(1)) {
            case "lighten":
                hsv[2] = clamp(hsv[2] + amount);
                break;
            case "darken":
                hsv[2] = clamp(hsv[2] - amount);
                break;
            case "saturate":
                hsv[1] = clamp(hsv[1] + amount);
                break;
            case "desaturate":
                hsv[1] = clamp(hsv[1] - amount);
                break;
            case "shiftHue":
                hsv[0] = modulo(hsv[0] + amount, 1);
                break;
            default:
                throw new IllegalArgumentException("Unknown color " + expression);
        }
        return fromHsv(hsv, color[3]);
    }

    private static int[] fromDigits(String digits) {
        int[] color = {0, 0, 0, 255};
        for (int i = 0; i < digits.length() / 2; i++) {
            color[i] = Integer.parseInt(digits.substring(2 * i, 2 * i + 2), 16);
        }
        return color;
    }

    private static String toText(int[] color) {
        String text = String.format(Locale.ROOT, "#%02X%02X%02X", color[0], color[1], color[2]);
        return color[3] == 255 ? text : text + String.format(Locale.ROOT, "%02X", color[3]);
    }

    private static double[] toHsv(int[] color) {
        double r = color[0] / 255.0;
        double g = color[1] / 255.0;
        double b = color[2] / 255.0;
        double max = Math.max(r, Math.max(g, b));
        double range = max - Math.min(r, Math.min(g, b));
        double hue = 0;
        if (range != 0) {
            if (max == r) {
                hue = modulo((g - b) / range, 6) / 6;
            } else if (max == g) {
                hue = ((b - r) / range + 2) / 6;
            } else {
                hue = ((r - g) / range + 4) / 6;
            }
        }
        return new double[]{hue, max > 0 ? range / max : 0, max};
    }

    private static int[] fromHsv(double[] hsv, int alpha) {
        double hue = hsv[0] * 6;
        double c = hsv[2] * hsv[1];
        double x = (1 - Math.abs(modulo(hue, 2) - 1)) * c;
        double m = hsv[2] - c;
        double[] rgb;
        if (hue < 1) {
            rgb = new double[]{c, x, 0};
        } else if (hue < 2) {
            rgb = new double[]{x, c, 0};
        } else if (hue < 3) {
            rgb = new double[]{0, c, x};
        } else if (hue < 4) {
            rgb = new double[]{0, x, c};
        } else if (hue < 5) {
            rgb = new double[]{x, 0, c};
        } else {
            rgb = new double[]{c, 0, x};
        }
        int[] color = {0, 0, 0, alpha};
        for (int i = 0; i < 3; i++) color[i] = (int) Math.floor((rgb[i] + m) * 255 + 0.5);
        return color;
    }

    private static double clamp(double value) {
        return Math.max(0, Math.min(1, value));
    }

    private static double modulo(double value, double divisor) {
        return value - Math.floor(value / divisor) * divisor;
    }

    // endregion
}
