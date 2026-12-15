package qa.sitecheck.context;

import com.microsoft.playwright.APIRequestContext;
import com.microsoft.playwright.APIResponse;
import com.microsoft.playwright.PlaywrightException;
import com.microsoft.playwright.options.RequestOptions;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * Result of requesting one URL; status 0 means the request itself failed (DNS, TLS, timeout).
 *
 * @param status      the HTTP status after redirects, or 0 when no answer came
 * @param contentType the {@code Content-Type} header, or empty
 * @param head        the first bytes of the body, when they were requested (to verify file signatures)
 * @param error       why no answer came, or null when one did
 */
public record HttpCheck(int status, String contentType, byte[] head, String error) {

    private static final int SIGNATURE_BYTES = 16;

    /**
     * HEAD first (cheap); GET when HEAD is refused or fails, because some servers answer HEAD wrongly. Not after a 429
     * (too many requests): a second request would only add to the load.
     *
     * @param client the HTTP client to ask with
     * @param url    the address to check
     * @return the answer; never throws for a failed request
     */
    public static HttpCheck of(APIRequestContext client, String url) {
        try {
            APIResponse head = client.head(url, RequestOptions.create().setMaxRedirects(10));
            try {
                if (head.status() < 400 || head.status() == 429) {
                    return new HttpCheck(head.status(), contentType(head), new byte[0], null);
                }
            } finally {
                head.dispose();
            }
        } catch (PlaywrightException e) {
            // some servers drop HEAD requests: GET decides
        }
        return get(client, url, RequestOptions.create());
    }

    /**
     * GET of only the first bytes of a file (a Range request), enough to check its signature.
     *
     * @param client the HTTP client to ask with
     * @param url    the file's address
     * @return the answer, with the file's first bytes in {@link #head()}
     */
    public static HttpCheck ofFileStart(APIRequestContext client, String url) {
        return get(client, url, RequestOptions.create().setHeader("Range", "bytes=0-" + (SIGNATURE_BYTES - 1)));
    }

    /** @return true for 200, or 206 for a Range request */
    public boolean ok() {
        return status == 200 || status == 206;
    }

    /** @return true when no answer came at all (DNS, TLS, timeout, reset) */
    public boolean failedToConnect() {
        return status == 0;
    }

    /** @return true when the server cut the connection without an answer, as firewalls do with unwanted visitors */
    public boolean connectionReset() {
        return failedToConnect() && error != null && error.contains("ECONNRESET");
    }

    /** @return true when the connection failed because of the server's TLS certificate */
    public boolean certificateProblem() {
        return failedToConnect() && error != null
                && error.toLowerCase(Locale.ROOT).matches(".*(certificate|cert_|ssl|tls).*");
    }

    /**
     * Compares the first bytes of the body with a file signature.
     *
     * @param signature the expected start, e.g. {@code %PDF}
     * @return true when the body starts with it
     */
    public boolean startsWith(String signature) {
        return new String(head, StandardCharsets.ISO_8859_1).startsWith(signature);
    }

    /** @return "HTTP 404", or "no response: ..." with the reason, as shown in a failure */
    @Override
    public String toString() {
        return failedToConnect() ? "no response: " + error : "HTTP " + status;
    }

    /**
     * Sends a GET and keeps only what the checks need, so the body is not held in memory.
     *
     * @param client  the HTTP client to ask with
     * @param url     the address
     * @param options extra headers, e.g. a Range
     * @return the answer, or status 0 with the reason when none came
     */
    private static HttpCheck get(APIRequestContext client, String url, RequestOptions options) {
        try {
            APIResponse get = client.get(url, options.setMaxRedirects(10));
            try {
                byte[] body = get.body();
                return new HttpCheck(get.status(), contentType(get),
                        Arrays.copyOf(body, Math.min(body.length, SIGNATURE_BYTES)), null);
            } finally {
                get.dispose();
            }
        } catch (PlaywrightException e) {
            return new HttpCheck(0, "", new byte[0], errorMessage(e));
        }
    }

    /**
     * Reads the content type.
     *
     * @param response an answer
     * @return its {@code Content-Type} header, or empty
     */
    private static String contentType(APIResponse response) {
        return response.headers().getOrDefault("content-type", "");
    }

    /**
     * Playwright wraps driver errors as "Error {\n message='...'": keep the actual message.
     *
     * @param e the failure of a request
     * @return the driver's message, or the first line of the exception's
     */
    private static String errorMessage(PlaywrightException e) {
        String text = String.valueOf(e.getMessage());
        return text.lines().map(String::trim)
                .filter(line -> line.startsWith("message="))
                .map(line -> line.substring("message=".length()).replaceAll("^'|'$", ""))
                .findFirst()
                .orElse(text.lines().findFirst().orElse(e.toString()));
    }
}
