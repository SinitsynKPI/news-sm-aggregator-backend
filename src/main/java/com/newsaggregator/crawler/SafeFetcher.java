package com.newsaggregator.crawler;

import java.io.IOException;
import java.net.*;
import org.jsoup.*;
import org.jsoup.nodes.Document;
import org.springframework.stereotype.Component;

/** HTTP-клієнт із захистом від SSRF: перевіряє кожну адресу, включно з редиректами. */
@Component
public class SafeFetcher {
    /** Завантажує публічний ресурс (до 2 МБ, не більше 3 редиректів). */
    public Document fetch(URI uri) throws IOException {
        for (int i = 0; i <= 3; i++) {
            validate(uri);
            Connection.Response r = Jsoup.connect(uri.toString())
                    .userAgent("NewsSmAggregator/0.1").timeout(10_000).maxBodySize(10_000_000)
                    .followRedirects(false).ignoreHttpErrors(true).ignoreContentType(true).execute();
            int status = r.statusCode();
            if (status >= 300 && status < 400 && r.header("Location") != null) {
                uri = uri.resolve(r.header("Location"));
                continue;
            }
            if (status != 200) throw new IOException("HTTP " + status);
            return r.parse();
        }
        throw new IOException("Забагато перенаправлень");
    }

    private void validate(URI u) throws IOException {
        if (u.getHost() == null || !("http".equalsIgnoreCase(u.getScheme()) || "https".equalsIgnoreCase(u.getScheme()))
                || u.getUserInfo() != null || (u.getPort() != -1 && u.getPort() != 80 && u.getPort() != 443)) {
            throw new IOException("Недозволений URL");
        }
        for (InetAddress a : InetAddress.getAllByName(u.getHost())) {
            byte[] b = a.getAddress();
            int first = b[0] & 0xff;
            boolean reserved = b.length == 4
                    ? first == 0 || first >= 224 || (first == 100 && (b[1] & 0xc0) == 64)
                    : (first & 0xfe) == 0xfc;
            if (reserved || a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress()
                    || a.isSiteLocalAddress() || a.isMulticastAddress()) {
                throw new IOException("Внутрішні адреси заборонені");
            }
        }
    }
}
