package com.jobscout.jobsearch.amdocs;

import com.jobscout.jobsearch.model.DiscoveredJob;
import com.jobscout.jobsearch.model.JobSyncResult;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/job-search/amdocs")
public class AmdocsJobSearchController {
    private final AmdocsJobSearchService searchService;
    private final AmdocsJobPersistenceService persistenceService;

    public AmdocsJobSearchController(AmdocsJobSearchService searchService,
            AmdocsJobPersistenceService persistenceService) {
        this.searchService = searchService;
        this.persistenceService = persistenceService;
    }

    @GetMapping
    public List<DiscoveredJob> search(@RequestParam(defaultValue = "Java") String query,
            @RequestParam(defaultValue = "India") String location,
            @RequestParam(defaultValue = "0") int start) {
        return searchService.search(query, location, start);
    }

    @PostMapping("/sync")
    public JobSyncResult searchAndSave(@RequestParam(defaultValue = "Java") String query,
            @RequestParam(defaultValue = "India") String location,
            @RequestParam(defaultValue = "0") int start) {
        return persistenceService.searchAndSave(query, location, start);
    }
}
