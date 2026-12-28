package com.jobscout.jobsearch.amdocs;

import com.jobscout.company.Company;
import com.jobscout.company.CompanyRepository;
import com.jobscout.company.InteractionType;
import com.jobscout.job.JobPosting;
import com.jobscout.job.JobPostingRepository;
import com.jobscout.jobsearch.model.DiscoveredJob;
import com.jobscout.jobsearch.model.JobSyncResult;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class AmdocsJobPersistenceService {
    private static final String COMPANY_KEY = "AMDOCS";
    private static final String COMPANY_NAME = "Amdocs";
    private static final String CAREER_URL = "https://jobs.amdocs.com/careers";
    private final CompanyRepository companyRepository;
    private final JobPostingRepository jobRepository;
    private final AmdocsJobSearchService searchService;

    public AmdocsJobPersistenceService(CompanyRepository companyRepository,
            JobPostingRepository jobRepository, AmdocsJobSearchService searchService) {
        this.companyRepository = companyRepository;
        this.jobRepository = jobRepository;
        this.searchService = searchService;
    }

    @Transactional
    public JobSyncResult searchAndSave(String query, String location, int start) {
        List<DiscoveredJob> jobs = searchService.search(query, location, start);
        Company company = companyRepository.findByCompanyKey(COMPANY_KEY)
                .orElseGet(() -> companyRepository.save(new Company(
                        COMPANY_KEY, COMPANY_NAME, CAREER_URL, InteractionType.API, true)));
        int inserted = 0, updated = 0, skipped = 0;
        for (DiscoveredJob job : jobs) {
            if (job.externalJobId() == null || job.externalJobId().isBlank()
                    || job.title() == null || job.title().isBlank()) { skipped++; continue; }
            JobPosting existing = jobRepository.findByCompanyAndExternalJobId(company, job.externalJobId()).orElse(null);
            if (existing == null) {
                jobRepository.save(new JobPosting(company, job.externalJobId(), job.title(), job.location(),
                        job.description(), job.jobUrl(), job.postedDate()));
                inserted++;
            } else {
                existing.updateDetails(job.title(), job.location(), job.description(), job.jobUrl(), job.postedDate());
                updated++;
            }
        }
        return new JobSyncResult(COMPANY_NAME, jobs.size(), inserted, updated, skipped);
    }
}
