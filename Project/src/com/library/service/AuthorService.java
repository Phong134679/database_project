package com.library.service;

import com.library.exception.ResourceNotFoundException;
import com.library.repository.AuthorRepository;
import com.library.validation.DataValidator;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Service coordinating AUTHOR queries and indexed AUTHOR_OF.author_id resource lookups.
 */
public class AuthorService {

    private AuthorRepository authorRepository;

    public AuthorService() {
        this(new AuthorRepository());
    }

    public AuthorService(AuthorRepository authorRepository) {
        this.authorRepository = authorRepository;
    }

    public List<Map<String, Object>> getAllAuthorsWithResources() {
        return authorRepository.findAllWithResources();
    }

    public Map<String, Object> getAuthorWithResources(int authorId) {
        DataValidator.validatePositiveId(authorId, "Author ID");
        Map<String, Object> author = authorRepository.findDetailedById(authorId);
        if (author == null) {
            throw new ResourceNotFoundException("Tác giả (AUTHOR)", authorId);
        }
        List<Map<String, Object>> resources = authorRepository.findResourcesByAuthorId(authorId);
        Map<String, Object> result = new LinkedHashMap<>(author);
        result.put("resources", resources);
        result.put("resourceCount", resources.size());
        return result;
    }

    public AuthorRepository getAuthorRepository() {
        return authorRepository;
    }

    public void setAuthorRepository(AuthorRepository authorRepository) {
        this.authorRepository = authorRepository;
    }
}
