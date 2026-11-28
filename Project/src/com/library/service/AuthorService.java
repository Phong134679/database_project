package com.library.service;

import com.library.exception.InvalidInputException;
import com.library.exception.ResourceNotFoundException;
import com.library.model.Author;
import com.library.model.Person;
import com.library.repository.AuthorRepository;
import com.library.repository.PersonRepository;
import com.library.util.TransactionManager;
import com.library.validation.DataValidator;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Service coordinating AUTHOR queries, indexed AUTHOR_OF.author_id resource lookups,
 * and explicit AUTHOR-PERSON link confirmation.
 */
public class AuthorService {

    private AuthorRepository authorRepository;
    private PersonRepository personRepository;

    public AuthorService() {
        this(new AuthorRepository(), new PersonRepository());
    }

    public AuthorService(AuthorRepository authorRepository) {
        this(authorRepository, new PersonRepository());
    }

    public AuthorService(AuthorRepository authorRepository, PersonRepository personRepository) {
        this.authorRepository = authorRepository;
        this.personRepository = personRepository;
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

    /**
     * Confirms an explicit link between an existing AUTHOR and an existing PERSON.
     * Enforces UNIQUE(AUTHOR.person_id) and prevents overwriting unless overwrite=true.
     */
    public Map<String, Object> linkAuthorToPerson(int authorId, int personId) {
        return linkAuthorToPerson(authorId, personId, false);
    }

    public Map<String, Object> linkAuthorToPerson(int authorId, int personId, boolean overwrite) {
        DataValidator.validatePositiveId(authorId, "Author ID");
        DataValidator.validatePositiveId(personId, "Person ID");

        TransactionManager.executeInTransaction(conn -> {
            Author author = authorRepository.findByIdForUpdate(conn, authorId);
            if (author == null) {
                throw new ResourceNotFoundException("Tác giả (AUTHOR)", authorId);
            }

            Person person = personRepository.findById(conn, personId);
            if (person == null) {
                throw new ResourceNotFoundException("Người dùng (PERSON)", personId);
            }

            if (author.getPersonId() != null) {
                if (author.getPersonId() == personId) {
                    throw new InvalidInputException("Tác giả #" + authorId + " đã liên kết với Person #" + personId + " rồi.");
                }
                if (!overwrite) {
                    throw new InvalidInputException(
                            "Tác giả #" + authorId + " (" + author.getAuthorName() + ") đã liên kết với Person #"
                                    + author.getPersonId() + "; yêu cầu xác nhận ghi đè nếu muốn thay đổi.");
                }
            }

            Author existingForPerson = authorRepository.findByPersonId(conn, personId);
            if (existingForPerson != null && existingForPerson.getAuthorId() != authorId) {
                throw new InvalidInputException(
                        "Person #" + personId + " (" + person.getName() + ") đã liên kết với Tác giả #"
                                + existingForPerson.getAuthorId() + " (" + existingForPerson.getAuthorName()
                                + "); một PERSON không thể liên kết với nhiều AUTHOR.");
            }

            authorRepository.updatePersonLink(conn, authorId, personId);
            return null;
        });

        Map<String, Object> updated = authorRepository.findDetailedById(authorId);
        Map<String, Object> result = new LinkedHashMap<>(updated);
        result.put("success", true);
        result.put("overwritten", overwrite);
        result.put("message", (overwrite ? "Ghi đè liên kết" : "Xác nhận liên kết")
                + " Tác giả #" + authorId + " với Person #" + personId + " thành công.");
        return result;
    }

    public AuthorRepository getAuthorRepository() {
        return authorRepository;
    }

    public void setAuthorRepository(AuthorRepository authorRepository) {
        this.authorRepository = authorRepository;
    }
}
