package com.jobscout.jobsearch.amdocs;

import com.fasterxml.jackson.databind.JsonNode;
import com.jobscout.jobsearch.model.DiscoveredJob;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class AmdocsJobParser {
    private static final ZoneId POSTING_DATE_ZONE = ZoneId.of("Asia/Kolkata");

    public List<JsonNode> extractPositions(JsonNode response) {
        JsonNode positions = response.path("data").path("positions");
        if (!positions.isArray()) return List.of();
        List<JsonNode> result = new ArrayList<>();
        positions.forEach(result::add);
        return result;
    }

    public DiscoveredJob parseJob(JsonNode response) {
        JsonNode job = response.path("data");
        if (job.isMissingNode() || job.isNull() || job.isEmpty()) {
            throw new IllegalArgumentException("Amdocs job details response does not contain data");
        }
        String description = Jsoup.parse(job.path("jobDescription").asText("")).text();
        List<String> locations = new ArrayList<>();
        JsonNode nodes = job.path("locations");
        if (nodes.isArray()) nodes.forEach(node -> {
            String value = node.asText("").trim();
            if (!value.isBlank() && !locations.contains(value)) locations.add(value);
        });
        if (locations.isEmpty() && job.hasNonNull("location")) locations.add(job.path("location").asText());

        LocalDate postedDate = null;
        long postedTs = job.path("postedTs").asLong(0);
        if (postedTs > 0) postedDate = Instant.ofEpochSecond(postedTs).atZone(POSTING_DATE_ZONE).toLocalDate();

        String url = job.path("publicUrl").asText("");
        if (url.isBlank()) {
            String positionUrl = job.path("positionUrl").asText("");
            if (!positionUrl.isBlank()) url = positionUrl.startsWith("http")
                    ? positionUrl : "https://jobs.amdocs.com" + positionUrl;
        }
        String externalId = firstNonBlank(job.path("atsJobId").asText(""),
                job.path("displayJobId").asText(""), job.path("id").asText(""));
        return new DiscoveredJob("Amdocs", externalId, job.path("name").asText(""),
                String.join(" | ", locations), description, url, postedDate,
                job.path("workLocationOption").asText(""));
    }

    public boolean matchesSearchPhrases(DiscoveredJob job, String phrases) {
        if (phrases == null || phrases.isBlank()) return true;
        String title = job.title() == null ? "" : job.title().toLowerCase(Locale.ROOT);
        for (String phrase : phrases.split("[,;]")) {
            String term = phrase.trim().toLowerCase(Locale.ROOT);
            if (!term.isBlank() && title.contains(term)) return true;
        }
        return false;
    }

    private String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value;
        return "";
    }
}
