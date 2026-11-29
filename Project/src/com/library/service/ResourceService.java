package com.library.service;

import com.library.exception.DatabaseException;
import com.library.exception.ResourceNotFoundException;
import com.library.model.Person;
import com.library.model.UniversityMember;
import com.library.repository.AuthorRepository;
import com.library.repository.BorrowRepository;
import com.library.repository.GrantedLicenseRepository;
import com.library.repository.PersonRepository;
import com.library.repository.ResourceRepository;
import com.library.repository.UniversityMemberRepository;
import com.library.util.DatabaseConnection;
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
    private PersonRepository personRepository;
    private UniversityMemberRepository memberRepository;
    private BorrowRepository borrowRepository;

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
        this.personRepository = new PersonRepository();
        this.memberRepository = new UniversityMemberRepository();
        this.borrowRepository = new BorrowRepository();
    }

    /**
     * Read-only eligibility evaluation for both physical borrowing and digital reading
     * on any RESOURCE. Never writes ACCESS_LOG, BORROW, BOOK_COPY, or license tables.
     */
    public Map<String, Object> evaluateEligibility(Integer personId, int resourceId) {
        DataValidator.validatePositiveId(resourceId, "Resource ID");
        if (personId != null) {
            DataValidator.validatePositiveId(personId, "Person ID");
        }

        try (Connection conn = DatabaseConnection.getConnection()) {
            conn.setReadOnly(true);

            Map<String, Object> resource = resourceRepository.findDetailedById(conn, resourceId);
            if (resource == null) {
                throw new ResourceNotFoundException("Tài nguyên (Resource)", resourceId);
            }

            boolean isPublic = Boolean.TRUE.equals(resource.get("isPublic"));
            boolean isPhysicalBook = Boolean.TRUE.equals(resource.get("isPhysicalBook"));
            boolean isDigitalJournal = Boolean.TRUE.equals(resource.get("isDigitalJournal"));
            int availableCopies = ((Number) resource.get("availableCopies")).intValue();

            boolean isGuest = (personId == null);
            Person person = isGuest ? null : personRepository.findById(conn, personId);
            boolean personExists = (!isGuest && person != null);
            boolean isAuthor = personExists && resourceRepository.isAuthorOfResource(conn, personId, resourceId);

            boolean hasRequiredLicenses = resourceRepository.countRequiredLicenses(conn, resourceId) > 0;
            boolean hasAllLicenses = personExists && hasRequiredLicenses
                    && grantedLicenseRepository.countGrantedRequiredLicenses(conn, personId, resourceId)
                    == resourceRepository.countRequiredLicenses(conn, resourceId);

            // 1. Evaluate physical borrow eligibility
            boolean canBorrow = false;
            String borrowReason;
            if (!isPhysicalBook) {
                borrowReason = "Tài nguyên không có bản in vật lý (PHYSICAL_BOOK).";
            } else if (isGuest) {
                borrowReason = "Guest không được phép mượn bản in; chỉ UNIVERSITY_MEMBER mới được mượn (BR01).";
            } else if (!personExists) {
                borrowReason = "PERSON ID không tồn tại.";
            } else {
                UniversityMember member = memberRepository.findByPersonId(conn, personId);
                if (member == null) {
                    borrowReason = "Người dùng không phải UNIVERSITY_MEMBER; chỉ thành viên đại học mới được mượn sách (BR01).";
                } else {
                    int quota = "FACULTY".equalsIgnoreCase(member.getMemberType())
                            ? MemberService.FACULTY_QUOTA : MemberService.STUDENT_QUOTA;
                    if (borrowRepository.countOverdueByMemberId(conn, member.getMemberId()) > 0) {
                        borrowReason = "Thành viên đang có sách mượn quá hạn chưa trả (BR05).";
                    } else if (borrowRepository.countUnpaidFinesByMemberId(conn, member.getMemberId()) > 0) {
                        borrowReason = "Thành viên đang có phiếu phạt chưa thanh toán (BR05).";
                    } else if (borrowRepository.countActiveByMemberId(conn, member.getMemberId()) >= quota) {
                        borrowReason = "Thành viên đã đạt hạn mức mượn tối đa (" + quota + " cuốn) (BR05).";
                    } else if (availableCopies <= 0) {
                        borrowReason = "Hiện không còn bản sao vật lý sẵn sàng (Available) để mượn (BR10).";
                    } else if (!isPublic && !isAuthor) {
                        if (!hasRequiredLicenses) {
                            borrowReason = "Sách private chưa khai báo License yêu cầu.";
                        } else if (!hasAllLicenses) {
                            borrowReason = "Thành viên chưa sở hữu đầy đủ License bắt buộc cho tài nguyên (BR04).";
                        } else {
                            canBorrow = true;
                            borrowReason = "Đủ điều kiện mượn bản in (đáp ứng thành viên, hạn mức, bản sao và đầy đủ License).";
                        }
                    } else {
                        canBorrow = true;
                        borrowReason = isAuthor
                                ? "Đủ điều kiện mượn bản in (tác giả được miễn kiểm tra License, còn " + availableCopies + " bản sao)."
                                : "Đủ điều kiện mượn bản in (tài nguyên công khai, còn " + availableCopies + " bản sao).";
                    }
                }
            }

            // 2. Evaluate digital read eligibility
            boolean canReadDigital = false;
            String digitalReason;
            if (!isDigitalJournal) {
                digitalReason = "Tài nguyên không có bản số (DIGITAL_JOURNAL).";
            } else if (isGuest) {
                if (isPublic) {
                    canReadDigital = true;
                    digitalReason = "Guest không định danh được phép đọc tài liệu số công khai (is_public = TRUE).";
                } else {
                    digitalReason = "Guest không định danh chỉ được đọc tài liệu số công khai.";
                }
            } else if (!personExists) {
                digitalReason = "PERSON ID không tồn tại.";
            } else if (isAuthor) {
                canReadDigital = true;
                digitalReason = "PERSON là tác giả của tài nguyên; được miễn kiểm tra License.";
            } else if (isPublic) {
                canReadDigital = true;
                digitalReason = "PERSON được phép đọc tài liệu số công khai (is_public = TRUE).";
            } else if (!hasRequiredLicenses) {
                digitalReason = "Tài liệu số không phải do PERSON này sáng tác và chưa khai báo License yêu cầu.";
            } else if (hasAllLicenses) {
                canReadDigital = true;
                digitalReason = "PERSON không phải tác giả nhưng sở hữu đầy đủ License bắt buộc.";
            } else {
                digitalReason = "PERSON không phải tác giả và chưa có đầy đủ License bắt buộc.";
            }

            // 3. Overall status (never labeled "cấp quyền")
            String eligibilityStatus;
            String statusLabel;
            if (canBorrow && canReadDigital) {
                eligibilityStatus = "ELIGIBLE_ALL";
                statusLabel = "Đủ điều kiện cho cả mượn bản in và đọc bản số";
            } else if (canBorrow && !isDigitalJournal) {
                eligibilityStatus = "ELIGIBLE_PHYSICAL";
                statusLabel = "Đủ điều kiện mượn bản in";
            } else if (canReadDigital && !isPhysicalBook) {
                eligibilityStatus = "ELIGIBLE_DIGITAL";
                statusLabel = "Đủ điều kiện đọc bản số";
            } else if (canReadDigital) {
                eligibilityStatus = "DIGITAL_ONLY";
                statusLabel = "Chỉ đủ điều kiện đọc bản số";
            } else if (canBorrow) {
                eligibilityStatus = "PHYSICAL_ONLY";
                statusLabel = "Chỉ đủ điều kiện mượn bản in";
            } else {
                eligibilityStatus = "NOT_ELIGIBLE";
                statusLabel = "Không đủ điều kiện";
            }

            Map<String, Object> result = new LinkedHashMap<>();
            result.put("resourceId", resource.get("resourceId"));
            result.put("title", resource.get("title"));
            result.put("topic", resource.get("topic"));
            result.put("resourceType", resource.get("resourceType"));
            result.put("isPhysicalBook", isPhysicalBook);
            result.put("isDigitalJournal", isDigitalJournal);
            result.put("isPublic", isPublic);
            result.put("availableCopies", availableCopies);
            result.put("totalCopies", resource.get("totalCopies"));
            result.put("format", resource.get("format"));
            result.put("fileSize", resource.get("fileSize"));
            result.put("personId", personId);
            result.put("personName", person != null ? person.getName() : null);
            result.put("isGuest", isGuest);
            result.put("isAuthor", isAuthor);
            result.put("canBorrow", canBorrow);
            result.put("borrowReason", borrowReason);
            result.put("canReadDigital", canReadDigital);
            result.put("digitalReason", digitalReason);
            result.put("eligibilityStatus", eligibilityStatus);
            result.put("statusLabel", statusLabel);
            return result;
        } catch (SQLException e) {
            throw new DatabaseException("Lỗi khi thẩm định quyền tài nguyên ID " + resourceId + ": " + e.getMessage(), e);
        }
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
