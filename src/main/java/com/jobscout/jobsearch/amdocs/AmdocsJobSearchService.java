package com.jobscout.jobsearch.amdocs;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobscout.jobsearch.model.DiscoveredJob;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Service
public class AmdocsJobSearchService {
    private static final String DOMAIN = "amdocs.com";
    private static final ZoneId POSTING_DATE_ZONE = ZoneId.of("Asia/Kolkata");
    private final RestClient restClient;
    private final AmdocsJobParser parser;
    private final int postedWithinMonths;

    public AmdocsJobSearchService(RestClient.Builder builder, AmdocsJobParser parser,
            @Value("${jobscout.search.posted-within-months:1}") int postedWithinMonths) {
        this.restClient = builder.baseUrl("https://jobs.amdocs.com")
                .defaultHeader("Accept", "application/json")
                .defaultHeader("Referer", "https://jobs.amdocs.com/careers")
                .build();
        this.parser = parser;
        this.postedWithinMonths = Math.max(0, postedWithinMonths);
    }

    public List<DiscoveredJob> search(String query, String location, int start) {
        JsonNode response = restClient.get().uri(uri -> uri.path("/api/pcsx/search")
                .queryParam("domain", DOMAIN).queryParam("query", query)
                .queryParam("location", location).queryParam("start", Math.max(0, start)).build())
                .retrieve().body(JsonNode.class);
        if (response == null || response.path("status").asInt(500) != 200)
            throw new IllegalStateException("Amdocs Eightfold job search API returned an unsuccessful response");

        List<DiscoveredJob> matches = new ArrayList<>();
        for (JsonNode position : parser.extractPositions(response)) {
            String id = position.path("id").asText("");
            if (id.isBlank()) continue;
            JsonNode details = restClient.get().uri(uri -> uri.path("/api/pcsx/position_details")
                    .queryParam("position_id", id).queryParam("domain", DOMAIN).build())
                    .retrieve().body(JsonNode.class);
            if (details == null || details.path("status").asInt(500) != 200) continue;
            DiscoveredJob job = parser.parseJob(details);
            LocalDate cutoff = LocalDate.now(POSTING_DATE_ZONE).minusMonths(postedWithinMonths);
            if (job.postedDate() != null && !job.postedDate().isBefore(cutoff)
                    && parser.matchesSearchPhrases(job, query)) matches.add(job);
        }
        return matches;
    }
}
