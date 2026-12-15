package qa.sitecheck.crawl;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The rules of a site's {@code robots.txt} that apply to every robot ({@code User-agent: *}), and the sitemaps it
 * names. Longest match wins, Allow beats Disallow on a tie, {@code *} and {@code $} work as in Google's parser.
 *
 * @param status   the HTTP status of {@code /robots.txt}; 0 when it did not answer
 * @param rules    the Allow and Disallow lines of the {@code *} group, in order
 * @param sitemaps the {@code Sitemap:} lines, anywhere in the file
 */
public record RobotsTxt(int status, List<Rule> rules, List<String> sitemaps) {

    /**
     * One Allow or Disallow line.
     *
     * @param allow true for Allow
     * @param path  the path pattern, as written
     */
    public record Rule(boolean allow, String path) {

        /**
         * Tells whether the rule covers a path.
         *
         * @param target the path and query to test
         * @return true when the pattern matches the start of the target
         */
        boolean matches(String target) {
            boolean anchored = path.endsWith("$");
            String body = anchored ? path.substring(0, path.length() - 1) : path;
            StringBuilder regex = new StringBuilder("^");
            for (String part : body.split("\\*", -1)) {
                if (regex.length() > 1) {
                    regex.append(".*");
                }
                regex.append(Pattern.quote(part));
            }
            if (anchored) {
                regex.append('$');
            }
            return Pattern.compile(regex.toString()).matcher(target).find();
        }
    }

    /**
     * The file a site without robots.txt has: everything allowed, no sitemap named.
     *
     * @param status the status the site answered, e.g. 404
     * @return the empty rules
     */
    public static RobotsTxt none(int status) {
        return new RobotsTxt(status, List.of(), List.of());
    }

    /**
     * Reads the file.
     *
     * @param status the HTTP status it came with
     * @param text   its content
     * @return the rules for every robot, and the sitemaps
     */
    public static RobotsTxt parse(int status, String text) {
        List<Rule> rules = new ArrayList<>();
        List<String> sitemaps = new ArrayList<>();
        boolean inStarGroup = false;
        boolean lastWasAgent = false;
        for (String rawLine : text.split("\\R")) {
            String line = rawLine.replaceAll("#.*$", "").trim();
            int colon = line.indexOf(':');
            if (colon < 0) {
                continue;
            }
            String field = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            switch (field) {
                case "user-agent" -> {
                    // consecutive User-agent lines share one group
                    boolean star = value.equals("*");
                    inStarGroup = lastWasAgent ? inStarGroup || star : star;
                    lastWasAgent = true;
                }
                case "allow", "disallow" -> {
                    lastWasAgent = false;
                    // an empty Disallow allows everything: no rule
                    if (inStarGroup && !value.isEmpty()) {
                        rules.add(new Rule(field.equals("allow"), value));
                    }
                }
                case "sitemap" -> sitemaps.add(value);
                default -> lastWasAgent = false;
            }
        }
        return new RobotsTxt(status, List.copyOf(rules), List.copyOf(sitemaps));
    }

    /**
     * Applies the rules to one address of the site.
     *
     * @param pathAndQuery the path, with its query if any, e.g. {@code /search?q=x}
     * @return true when robots may fetch it
     */
    public boolean allows(String pathAndQuery) {
        Optional<Rule> winner = rules.stream().filter(rule -> rule.matches(pathAndQuery))
                .max(Comparator.comparingInt((Rule rule) -> rule.path().length())
                        .thenComparing(Rule::allow));
        return winner.map(Rule::allow).orElse(true);
    }

    /** @return true when the file shuts every robot out of the whole site */
    public boolean disallowsEverything() {
        return !allows("/");
    }
}
