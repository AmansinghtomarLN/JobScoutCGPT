package com.jobscout.jobsearch.adobe;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.jobscout.jobsearch.model.DiscoveredJob;
import org.jsoup.Connection;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class AdobeJobSearchService {
    private static final String BASE_URL = "https://careers.adobe.com";
    private static final String SEARCH_PAGE = BASE_URL + "/us/en/c/engineering-and-product-jobs";
    private static final ZoneId POSTING_DATE_ZONE = ZoneId.of("Asia/Kolkata");
    private static final int PAGE_SIZE = 100;
    private final ObjectMapper mapper;
    private final AdobeJobParser parser;
    private final int postedWithinMonths;

    public AdobeJobSearchService(ObjectMapper mapper, AdobeJobParser parser,
            @Value("${jobscout.search.posted-within-months:1}") int postedWithinMonths) {
        this.mapper = mapper;
        this.parser = parser;
        this.postedWithinMonths = Math.max(0, postedWithinMonths);
    }

    public List<DiscoveredJob> search(String query, String location, int start) {
        try {
            Connection.Response page = Jsoup.connect(SEARCH_PAGE)
                    .userAgent("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/131 Safari/537.36")
                    .header("Accept", "text/html,application/xhtml+xml")
                    .timeout(30000).execute();
            String html = page.body();
            JsonNode pageData = parser.parsePageData(html, mapper);
            String refNum = findRefNum(pageData);
            if (refNum.isBlank()) {
                java.util.regex.Matcher refMatcher = java.util.regex.Pattern
                        .compile("(?i)[\\\"\\']refNum[\\\"\\']\\s*:\\s*[\\\"\\']([^\\\"\\']+)")
                        .matcher(html);
                if (refMatcher.find()) refNum = refMatcher.group(1).trim();
            }
            if (refNum.isBlank()) {
                throw new IllegalStateException("Adobe Phenom refNum was not found in page data (page URL: "
                        + page.url() + ", page data fields: " + pageData.fieldNames().toString() + ")");
            }

            String csrfToken = extractCsrfToken(html);
            Map<String, String> cookies = page.cookies();
            List<DiscoveredJob> matches = new ArrayList<>();
            LocalDate cutoff = LocalDate.now(POSTING_DATE_ZONE).minusMonths(postedWithinMonths);
            int offset = Math.max(0, start);
            int pagesRead = 0;

            while (pagesRead++ < 10) {
                ObjectNode request = mapper.createObjectNode();
                request.put("lang", "en_us");
                request.put("deviceType", "desktop");
                request.put("country", "us");
                request.put("pageName", "search-results");
                request.put("ddoKey", "refineSearch");
                request.put("from", offset);
                request.put("size", PAGE_SIZE);
                request.put("jobs", true);
                request.put("counts", false);
                request.put("siteType", "external");
                request.put("keywords", query == null ? "" : query);
                request.put("global", true);
                request.put("refNum", refNum);
                request.put("selected_fields", mapper.createObjectNode());
                request.put("locationData", mapper.createObjectNode());

                Connection post = Jsoup.connect(BASE_URL + "/widgets").ignoreContentType(true)
                        .ignoreHttpErrors(true)
                        .method(Connection.Method.POST).header("Content-Type", "application/json")
                        .header("Accept", "application/json").header("Origin", BASE_URL)
                        .header("Referer", SEARCH_PAGE).cookies(cookies).requestBody(mapper.writeValueAsString(request))
                        .timeout(30000);
                if (!csrfToken.isBlank()) post.header("x-csrf-token", csrfToken);
                JsonNode response = executeWidgetRequest(post, "Adobe job search");
                List<JsonNode> jobs = parser.extractJobs(response);
                if (jobs.isEmpty()) break;

                for (JsonNode listing : jobs) {
                    if (!parser.isEngineeringAndProduct(listing)) continue;
                    JsonNode detail = fetchDetails(listing, refNum, cookies, csrfToken);
                    DiscoveredJob job = parser.parseJob(listing, detail);
                    if (job.externalJobId().isBlank() || job.title().isBlank()) continue;
                    if (job.postedDate() == null || job.postedDate().isBefore(cutoff)) continue;
                    if (location != null && !location.isBlank()
                            && !job.location().toLowerCase(Locale.ROOT).contains(location.toLowerCase(Locale.ROOT))) continue;
                    if (parser.matchesSearchPhrases(job, query)) matches.add(job);
                }
                if (jobs.size() < PAGE_SIZE) break;
                offset += jobs.size();
            }
            return matches;
        } catch (Exception e) {
            if (e instanceof RuntimeException runtime) throw runtime;
            throw new IllegalStateException("Unable to scrape Adobe Engineering and Product jobs", e);
        }
    }

    private JsonNode fetchDetails(JsonNode listing, String refNum, Map<String, String> cookies, String csrfToken)
            throws Exception {
        String jobSeqNo = firstNonBlank(listing.path("jobSeqNo").asText(""), listing.path("jobId").asText(""));
        ObjectNode request = mapper.createObjectNode();
        request.put("lang", "en_us");
        request.put("deviceType", "desktop");
        request.put("country", "us");
        request.put("pageName", "job");
        request.put("ddoKey", "jobDetail");
        request.put("jobSeqNo", jobSeqNo);
        request.put("siteType", "external");
        request.put("refNum", refNum);
        Connection post = Jsoup.connect(BASE_URL + "/widgets").ignoreContentType(true)
                .ignoreHttpErrors(true)
                .method(Connection.Method.POST).header("Content-Type", "application/json")
                .header("Accept", "application/json").header("Origin", BASE_URL)
                .header("Referer", SEARCH_PAGE).cookies(cookies).requestBody(mapper.writeValueAsString(request))
                .timeout(30000);
        if (!csrfToken.isBlank()) post.header("x-csrf-token", csrfToken);
        return executeWidgetRequest(post, "Adobe job detail " + jobSeqNo);
    }

    private JsonNode executeWidgetRequest(Connection request, String operation) throws Exception {
        Connection.Response response = request.execute();
        int status = response.statusCode();
        String body = response.body();
        if (status < 200 || status >= 300) {
            String snippet = body == null ? "" : body.replaceAll("\\s+", " ").trim();
            if (snippet.length() > 1200) snippet = snippet.substring(0, 1200);
            throw new IllegalStateException(operation + " failed: HTTP " + status
                    + ", content-type=" + response.contentType() + ", response body=" + snippet);
        }
        try {
            return mapper.readTree(body);
        } catch (Exception e) {
            String snippet = body == null ? "" : body.replaceAll("\\s+", " ").trim();
            if (snippet.length() > 1200) snippet = snippet.substring(0, 1200);
            throw new IllegalStateException(operation + " returned non-JSON content: content-type="
                    + response.contentType() + ", response body=" + snippet, e);
        }
    }

    private String extractCsrfToken(String html) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("[\\\"]csrfToken[\\\"]\\s*:\\s*[\\\"]([^\\\"]+)")
                .matcher(html);
        return matcher.find() ? matcher.group(1) : "";
    }

    private String findRefNum(JsonNode node) {
        if (node == null || node.isNull()) return "";
        if (node.isObject()) {
            JsonNode direct = node.get("refNum");
            if (direct != null && direct.isValueNode() && !direct.asText().isBlank()) {
                return direct.asText().trim();
            }
            var fields = node.fields();
            while (fields.hasNext()) {
                String value = findRefNum(fields.next().getValue());
                if (!value.isBlank()) return value;
            }
        } else if (node.isArray()) {
            for (JsonNode child : node) {
                String value = findRefNum(child);
                if (!value.isBlank()) return value;
            }
        }
        return "";
    }

    private String firstNonBlank(String... values) {
        for (String value : values) if (value != null && !value.isBlank()) return value.trim();
        return "";
    }
}
