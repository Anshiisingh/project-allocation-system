package dev.allocation.nlp;

import dev.allocation.common.ApiException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class NlpClient {

    @ConfigurationProperties("nlp")
    public record Settings(String baseUrl, Duration readTimeout) {
    }

    private static final Logger log = LoggerFactory.getLogger(NlpClient.class);

    private final RestClient http;

    public NlpClient(Settings settings, RestClient.Builder builder) {
        // HTTP/1.1 only: the JDK client otherwise asks to upgrade to HTTP/2, which uvicorn
        // does not support.
        HttpClient jdk = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(3)).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(jdk);
        factory.setReadTimeout(settings.readTimeout());
        this.http = builder.baseUrl(settings.baseUrl()).requestFactory(factory).build();
    }

    public Nlp.GroupResponse group(Nlp.GroupRequest request) {
        return post("/v1/groups", request, Nlp.GroupResponse.class);
    }

    public Nlp.MatchResponse match(Nlp.MatchRequest request) {
        return post("/v1/matches", request, Nlp.MatchResponse.class);
    }

    /** Takes the same input as a match, and says where one more place would help. */
    public Nlp.BottleneckResponse bottlenecks(Nlp.MatchRequest request) {
        return post("/v1/bottlenecks", request, Nlp.BottleneckResponse.class);
    }

    public Nlp.RecommendResponse recommend(Nlp.RecommendRequest request) {
        return post("/v1/recommendations", request, Nlp.RecommendResponse.class);
    }

    public Nlp.PanelResponse panels(Nlp.PanelRequest request) {
        return post("/v1/panels", request, Nlp.PanelResponse.class);
    }

    /** What a researcher works on, going by the titles of their public ORCID record. */
    public Nlp.Expertise expertise(String orcid) {
        return call("/v1/expertise", () -> http.get().uri("/v1/expertise/{orcid}", orcid)
                .retrieve().body(Nlp.Expertise.class));
    }

    /** The same, for titles copied from Google Scholar, Scopus or a CV. */
    public Nlp.Expertise expertise(List<String> titles) {
        return post("/v1/expertise", new Nlp.TitlesRequest(titles), Nlp.Expertise.class);
    }

    /** The text of an uploaded PDF or Word file. */
    public String readDocument(byte[] content) {
        return call("/v1/documents", () -> http.post().uri("/v1/documents")
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(content)
                .retrieve().body(Nlp.DocumentText.class)).text();
    }

    public Nlp.SummaryResponse summarize(String text) {
        return post("/v1/summaries", new Nlp.SummaryRequest(text), Nlp.SummaryResponse.class);
    }

    private <T> T post(String path, Object body, Class<T> type) {
        return call(path, () -> http.post().uri(path).body(body).retrieve().body(type));
    }

    private static <T> T call(String path, Supplier<T> request) {
        try {
            return request.get();
        } catch (HttpClientErrorException.Conflict e) {
            // The service explains what is wrong, e.g. too few supervisor places.
            ProblemDetail problem = e.getResponseBodyAs(ProblemDetail.class);
            throw ApiException.conflict(problem == null ? "This is not possible" : problem.getDetail());
        } catch (RestClientException e) {
            log.error("NLP service call {} failed", path, e);
            throw ApiException.badGateway("The NLP service could not answer. Please try again.");
        }
    }
}
