package com.library.service;

import com.library.exception.ResourceNotFoundException;
import com.library.repository.AuthorRepository;
import com.library.repository.GrantedLicenseRepository;
import com.library.repository.ResourceRepository;
import com.library.util.TransactionManager;
import com.library.validation.DataValidator;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Service class coordinating general resource catalog queries and shared license entitlement checks.
 */
public class ResourceService {

    private ResourceRepository resourceRepository;
    private GrantedLicenseRepository grantedLicenseRepository;
    private AuthorRepository authorRepository;

    public ResourceService() {
        this(new ResourceRepository(), new GrantedLicenseRepository(), new AuthorRepository());
    }

    public ResourceService(ResourceRepository resourceRepository) {
        this(resourceRepository, new GrantedLicenseRepository(), new AuthorRepository());
    }

    public ResourceService(ResourceRepository resourceRepository, GrantedLicenseRepository grantedLicenseRepository) {
        this(resourceRepository, grantedLicenseRepository, new AuthorRepository());
    }

    public ResourceService(ResourceRepository resourceRepository,
                           GrantedLicenseRepository grantedLicenseRepository,
                           AuthorRepository authorRepository) {
        this.resourceRepository = resourceRepository;
        this.grantedLicenseRepository = grantedLicenseRepository;
        this.authorRepository = authorRepository;
    }

    public List<Map<String, Object>> getAllResourcesDetailed() {
        return resourceRepository.findAllResourcesDetailed();
    }

    /**
     * Creates a RESOURCE together with its single AUTHOR_OF row inside one transaction.
     */
    public Map<String, Object> createResourceWithAuthor(String title, String topic, boolean isPublic, int authorId) {
        DataValidator.validateNonEmptyString(title, "Tiêu đề tài nguyên");
        DataValidator.validatePositiveId(authorId, "Author ID");
        if (authorRepository.findById(authorId) == null) {
            throw new ResourceNotFoundException("Tác giả (AUTHOR)", authorId);
        }

        return TransactionManager.executeInTransaction(conn -> {
            int resourceId = resourceRepository.insertResource(conn, title.trim(), topic, isPublic);
            resourceRepository.insertAuthorOf(conn, resourceId, authorId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("resourceId", resourceId);
            result.put("title", title.trim());
            result.put("topic", topic);
            result.put("isPublic", isPublic);
            result.put("authorId", authorId);
            return result;
        });
    }

    /**
     * Checks whether at least one required license package is configured for the resource.
     */
    public boolean hasRequiredLicensesConfigured(Connection conn, int resourceId) throws SQLException {
        return resourceRepository.countRequiredLicenses(conn, resourceId) > 0;
    }

    /**
     * Shared Java equivalent of the former fn_has_all_required_licenses(person_id, resource_id):
     * returns true iff the resource requires at least one license AND the person holds all of them.
     */
    public boolean hasAllRequiredLicenses(Connection conn, int personId, int resourceId) throws SQLException {
        int requiredCount = resourceRepository.countRequiredLicenses(conn, resourceId);
        if (requiredCount == 0) {
            return false;
        }
        int grantedCount = grantedLicenseRepository.countGrantedRequiredLicenses(conn, personId, resourceId);
        return grantedCount == requiredCount;
    }

    public ResourceRepository getResourceRepository() {
        return resourceRepository;
    }

    public void setResourceRepository(ResourceRepository resourceRepository) {
        this.resourceRepository = resourceRepository;
    }

    public GrantedLicenseRepository getGrantedLicenseRepository() {
        return grantedLicenseRepository;
    }

    public void setGrantedLicenseRepository(GrantedLicenseRepository grantedLicenseRepository) {
        this.grantedLicenseRepository = grantedLicenseRepository;
    }
}
