package com.library.model;

/**
 * Represents an independent author identity (AUTHOR table).
 * personId is nullable: NULL means unlinked, non-NULL means linked to a verified PERSON.
 */
public class Author {
    private int authorId;
    private String authorName;
    private Integer personId;

    public Author() {
    }

    public Author(int authorId, String authorName, Integer personId) {
        this.authorId = authorId;
        this.authorName = authorName;
        this.personId = personId;
    }

    public int getAuthorId() {
        return authorId;
    }

    public void setAuthorId(int authorId) {
        this.authorId = authorId;
    }

    public String getAuthorName() {
        return authorName;
    }

    public void setAuthorName(String authorName) {
        this.authorName = authorName;
    }

    public Integer getPersonId() {
        return personId;
    }

    public void setPersonId(Integer personId) {
        this.personId = personId;
    }
}
