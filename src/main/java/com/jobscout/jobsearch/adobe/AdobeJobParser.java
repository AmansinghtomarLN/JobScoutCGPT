package com.jobscout.jobsearch.adobe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobscout.jobsearch.model.DiscoveredJob;
import org.jsoup.Jsoup;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class AdobeJobParser {
    private static final DateTimeFormatter[] DATE_FORMATS = {
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("MM/dd/yyyy"),
            DateTimeFormatter.ofPattern("M/d/yyyy"),
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)
    };

    public JsonNode parsePageData(String html, ObjectMapper mapper) {
        String marker = "phApp.ddo";
        int markerIndex = html.indexOf(marker);
        if (markerIndex < 0) throw new IllegalStateException("Adobe careers page did not expose Phenom page data");
        int start = html.indexOf('{', markerIndex);
        if (start < 0) throw new IllegalStateException("Adobe Phenom page data is malformed");
        int depth = 0;
        boolean quoted = false, escaped = false;
        for (int i = start; i < html.length(); i++) {
            char c = html.charAt(i);
            if (quoted) {
                if (escaped) escaped = false;
                else if (c == '\\\\') escaped = true;
                else if (c == '"') quoted = false;
            } else if (c == '"') quoted = true;
            else if (c == '{') depth++;
            else if (c == '}' && --depth == 0) {
                try { return mapper.readTree(html.substring(start, i + 1)); }
                catch (Exception e) { throw new IllegalStateException("Unable to parse Adobe Phenom page data", e); }
            }
        }
        throw new IllegalStateException("Adobe Phenom page data is incomplete");
    }

    public List<JsonNode> extractJobs(JsonNode response) {
        JsonNode jobs = response.path("refineSearch").path("data").path("jobs");
        if (!jobs.isArray()) throw new IllegalStateException("Adobe response did not contain refineSearch.data.jobs");
        List<JsonNode> result = new ArrayList<>();
        jobs.forEach(result::add);
        return result;
    }

    public DiscoveredJob parseJob(JsonNode listing, JsonNode detail) {
        JsonNode job = detail.path("jobDetail").path("data").path("job");
        if (job.isMissingNode() || job.isNull() || job.isEmpty()) job = listing;
        String descriptionHtml = firstNonBlank(job.path("description").asText(""),
                job.path("jobDescription").asText(""), listing.path("descriptionTeaser").asText(""));
        String description = Jsoup.parse(descriptionHtml).text();
        List<String> locations = new ArrayList<>();
        JsonNode multi = listing.path("multi_location");
        if (multi.isArray()) multi.forEach(n -> addLocation(locations, n.asText("")));
        JsonNode multiLocation = listing.path("multiLocation");
        if (multiLocation.isArray()) multiLocation.forEach(n -> addLocation(locations,
                firstNonBlank(n.path("locationDisplay").asText(""), n.path("cityStateCountry").asText(""),
                        n.path("cityCountry").asText(""), n.path("city").asText(""))));
        addLocation(locations, firstNonBlank(listing.path("location").asText(""),
                listing.path("cityStateCountry").asText(""),
                String.join(", ", List.of(listing.path("city").asText(""), listing.path("state").asText(""),
                        listing.path("country").asText("")).stream().filter(s -> !s.isBlank()).toList())));

        LocalDate posted = parseDate(firstNonBlank(listing.path("postedDate").asText(""),
                listing.path("dateCreated").asText(""), listing.path("createdDate").asText(""),
                job.path("postedDate").asText("")));
        String id = firstNonBlank(listing.path("jobId").asText(""), listing.path("jobSeqNo").asText(""),
                job.path("jobId").asText(""), job.path("jobSeqNo").asText(""));
        String url = firstNonBlank(job.path("applyUrl").asText(""), listing.path("applyUrl").asText(""));
        if (url.isBlank()) url = "https://careers.adobe.com/us/en/job/" + id;
        return new DiscoveredJob("Adobe", id, firstNonBlank(listing.path("title").asText(""),
                job.path("title").asText("")), String.join(" | ", locations), description, url, posted, "");
    }

    public boolean isEngineeringAndProduct(JsonNode job) {
        String category = job.path("category").asText("");
        if (category.toLowerCase(Locale.ROOT).contains("engineering and product")) return true;
        for (JsonNode item : job.path("multi_category")) {
            if (item.asText("").toLowerCase(Locale.ROOT).contains("engineering and product")) return true;
        }
        for (JsonNode item : job.path("multiCategory")) {
            String value = item.isObject() ? item.path("category").asText("") : item.asText("");
            if (value.toLowerCase(Locale.ROOT).contains("engineering and product")) return true;
        }
        return true; // Category landing page already scopes the results to Engineering and Product.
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

    private LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) return null;
        String date = value.trim();
        if (date.length() >= 10) {
            try { return LocalDate.parse(date.substring(0, 10)); } catch (DateTimeParseException ignored) { }
        }
        for (DateTimeFormatter format : DATE_FORMATS) {
            try { return LocalDate.parse(date, format); } catch (DateTimeParseException ignored) { }
        }
        return null;
    }

    private void addLocation(List<String> values, String value) {
        if (value != null && !value.isBlank() && !values.contains(value.trim())) values.add(value.trim());
    }

    private String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return "";
    }
}
