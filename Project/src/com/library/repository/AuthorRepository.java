package com.library.repository;

import com.library.exception.DatabaseException;
import com.library.model.Author;
import com.library.util.DatabaseConnection;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Repository for AUTHOR and AUTHOR_OF queries using indexed lookups on
 * AUTHOR.author_id (PK), AUTHOR.person_id (UNIQUE), and AUTHOR_OF.author_id (idx_author_of_author).
 */
public class AuthorRepository {

    public Author findByIdForUpdate(Connection conn, int authorId) throws SQLException {
        String sql = "SELECT author_id, author_name, person_id FROM AUTHOR WHERE author_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, authorId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRowToAuthor(rs);
                }
            }
        }
        return null;
    }

    public Author findByPersonId(Connection conn, int personId) throws SQLException {
        String sql = "SELECT author_id, author_name, person_id FROM AUTHOR WHERE person_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, personId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRowToAuthor(rs);
                }
            }
        }
        return null;
    }

    public void updatePersonLink(Connection conn, int authorId, int personId) throws SQLException {
        String sql = "UPDATE AUTHOR SET person_id = ? WHERE author_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, personId);
            ps.setInt(2, authorId);
            ps.executeUpdate();
        }
    }

    public Author findById(int authorId) {
        String sql = "SELECT author_id, author_name, person_id FROM AUTHOR WHERE author_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, authorId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapRowToAuthor(rs);
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Lỗi khi tra cứu tác giả ID " + authorId + ": " + e.getMessage(), e);
        }
        return null;
    }

    public Map<String, Object> findDetailedById(int authorId) {
        String sql = "SELECT a.author_id, a.author_name, a.person_id, " +
                     "       p.name AS person_name, p.email AS person_email, p.phone AS person_phone, " +
                     "       um.member_id, um.member_type " +
                     "FROM AUTHOR a " +
                     "LEFT JOIN PERSON p ON p.person_id = a.person_id " +
                     "LEFT JOIN UNIVERSITY_MEMBER um ON um.person_id = p.person_id " +
                     "WHERE a.author_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, authorId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapDetailedAuthorRow(rs);
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Lỗi khi tra cứu chi tiết tác giả ID " + authorId + ": " + e.getMessage(), e);
        }
        return null;
    }

    /**
     * Retrieves all authors with optional linked PERSON info and their authored resources.
     */
    public List<Map<String, Object>> findAllWithResources() {
        Map<Integer, Map<String, Object>> authorMap = new LinkedHashMap<>();
        String sql = "SELECT a.author_id, a.author_name, a.person_id, " +
                     "       p.name AS person_name, p.email AS person_email, p.phone AS person_phone, " +
                     "       um.member_id, um.member_type, " +
                     "       r.resource_id, r.title AS resource_title, r.topic AS resource_topic, r.is_public, " +
                     "       (pb.resource_id IS NOT NULL) AS is_physical_book, " +
                     "       (dj.resource_id IS NOT NULL) AS is_digital_journal " +
                     "FROM AUTHOR a " +
                     "LEFT JOIN PERSON p ON p.person_id = a.person_id " +
                     "LEFT JOIN UNIVERSITY_MEMBER um ON um.person_id = p.person_id " +
                     "LEFT JOIN AUTHOR_OF ao ON ao.author_id = a.author_id " +
                     "LEFT JOIN RESOURCE r ON r.resource_id = ao.resource_id " +
                     "LEFT JOIN PHYSICAL_BOOK pb ON pb.resource_id = r.resource_id " +
                     "LEFT JOIN DIGITAL_JOURNAL dj ON dj.resource_id = r.resource_id " +
                     "ORDER BY a.author_id ASC, r.resource_id ASC";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {

            while (rs.next()) {
                int authorId = rs.getInt("author_id");
                Map<String, Object> authorEntry = authorMap.get(authorId);
                if (authorEntry == null) {
                    authorEntry = mapDetailedAuthorRow(rs);
                    authorEntry.put("resources", new ArrayList<Map<String, Object>>());
                    authorMap.put(authorId, authorEntry);
                }

                int resourceId = rs.getInt("resource_id");
                if (!rs.wasNull()) {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> resources = (List<Map<String, Object>>) authorEntry.get("resources");
                    resources.add(mapResourceSummary(rs, resourceId));
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Lỗi khi truy xuất danh sách tác giả và tác phẩm: " + e.getMessage(), e);
        }

        List<Map<String, Object>> result = new ArrayList<>(authorMap.values());
        for (Map<String, Object> entry : result) {
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> resources = (List<Map<String, Object>>) entry.get("resources");
            entry.put("resourceCount", resources.size());
        }
        return result;
    }

    /**
     * Queries resources authored by the given authorId directly via indexed AUTHOR_OF.author_id.
     */
    public List<Map<String, Object>> findResourcesByAuthorId(int authorId) {
        List<Map<String, Object>> list = new ArrayList<>();
        String sql = "SELECT r.resource_id, r.title AS resource_title, r.topic AS resource_topic, r.is_public, " +
                     "       (pb.resource_id IS NOT NULL) AS is_physical_book, " +
                     "       (dj.resource_id IS NOT NULL) AS is_digital_journal, " +
                     "       pb.shelf_location, dj.url AS journal_url, dj.format AS journal_format " +
                     "FROM AUTHOR_OF ao " +
                     "INNER JOIN RESOURCE r ON r.resource_id = ao.resource_id " +
                     "LEFT JOIN PHYSICAL_BOOK pb ON pb.resource_id = r.resource_id " +
                     "LEFT JOIN DIGITAL_JOURNAL dj ON dj.resource_id = r.resource_id " +
                     "WHERE ao.author_id = ? " +
                     "ORDER BY r.resource_id ASC";

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, authorId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int resourceId = rs.getInt("resource_id");
                    Map<String, Object> item = mapResourceSummary(rs, resourceId);
                    item.put("shelfLocation", rs.getString("shelf_location"));
                    item.put("url", rs.getString("journal_url"));
                    item.put("format", rs.getString("journal_format"));
                    list.add(item);
                }
            }
        } catch (SQLException e) {
            throw new DatabaseException("Lỗi khi tra cứu tài nguyên theo tác giả ID " + authorId + ": " + e.getMessage(), e);
        }
        return list;
    }

    private Author mapRowToAuthor(ResultSet rs) throws SQLException {
        int personIdVal = rs.getInt("person_id");
        Integer personId = rs.wasNull() ? null : personIdVal;
        return new Author(
                rs.getInt("author_id"),
                rs.getString("author_name"),
                personId
        );
    }

    private Map<String, Object> mapDetailedAuthorRow(ResultSet rs) throws SQLException {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("authorId", rs.getInt("author_id"));
        map.put("authorName", rs.getString("author_name"));
        int personIdVal = rs.getInt("person_id");
        Integer personId = rs.wasNull() ? null : personIdVal;
        map.put("personId", personId);
        map.put("isLinkedToPerson", personId != null);
        map.put("personName", rs.getString("person_name"));
        map.put("personEmail", rs.getString("person_email"));
        map.put("personPhone", rs.getString("person_phone"));
        map.put("memberId", rs.getString("member_id"));
        map.put("memberType", rs.getString("member_type"));
        return map;
    }

    private Map<String, Object> mapResourceSummary(ResultSet rs, int resourceId) throws SQLException {
        boolean isPhysicalBook = rs.getBoolean("is_physical_book");
        boolean isDigitalJournal = rs.getBoolean("is_digital_journal");
        String resourceType;
        if (isPhysicalBook && isDigitalJournal) {
            resourceType = "BOTH";
        } else if (isPhysicalBook) {
            resourceType = "PHYSICAL_BOOK";
        } else if (isDigitalJournal) {
            resourceType = "DIGITAL_JOURNAL";
        } else {
            resourceType = "UNKNOWN";
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("resourceId", resourceId);
        res.put("title", rs.getString("resource_title"));
        res.put("topic", rs.getString("resource_topic"));
        res.put("isPublic", rs.getBoolean("is_public"));
        res.put("isPhysicalBook", isPhysicalBook);
        res.put("isDigitalJournal", isDigitalJournal);
        res.put("resourceType", resourceType);
        return res;
    }
}
