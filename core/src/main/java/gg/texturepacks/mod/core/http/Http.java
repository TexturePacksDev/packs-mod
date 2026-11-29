package gg.texturepacks.mod.core.http;

import java.io.IOException;

/**
 * A raw HTTP transport. Implementations: {@link UrlConnectionHttp} (Java 8, every version),
 * {@code HttpClientHttp} in the modern mod (java.net.http, HTTP/2), and the fixture transport.
 *
 * <p>Contract, so {@link HttpPipeline} can do the policy work in one place:
 * <ul>
 *   <li>send exactly the headers in the request (plus what the protocol needs);</li>
 *   <li>never follow redirects (the pipeline strips identity headers between hops);</li>
 *   <li>never decompress (the pipeline handles gzip);</li>
 *   <li>buffer the body up to {@link HttpRequest#maxBytes} unless {@link HttpRequest#stream} is set;</li>
 *   <li>return error statuses as responses, throw {@link IOException} only for transport failures.</li>
 * </ul>
 */
public interface Http {
    HttpResponse send(HttpRequest request) throws IOException;
}
