# ERD — Library Management System (Updated)

```mermaid
erDiagram
    PERSON ||--o| UNIVERSITY_MEMBER : "has membership"
    UNIVERSITY_MEMBER ||--o{ BORROW : "borrows"
    BOOK_COPY ||--o{ BORROW : "is borrowed in"
    BORROW ||--o{ FINE : "may incur"
    FINE ||--o{ PAYMENT_TRANSACTION : "has payments"

    PERSON |o--o| AUTHOR : "linked to"
    AUTHOR ||--o{ AUTHOR_OF : "authors"
    RESOURCE ||--|| AUTHOR_OF : "has exactly one author (business rule)"

    RESOURCE ||--o| PHYSICAL_BOOK : "physical subtype"
    RESOURCE ||--o| DIGITAL_JOURNAL : "digital subtype"
    PHYSICAL_BOOK ||--o{ BOOK_COPY : "has copies"
    DIGITAL_JOURNAL ||--o{ ACCESS_LOG : "has access records"
    PERSON o|--o{ ACCESS_LOG : "optional identity on access"

    RESOURCE ||--o{ RESOURCE_LICENSE : "requires"
    LICENSE_PACKAGE ||--o{ RESOURCE_LICENSE : "required by"
    PERSON ||--o{ GRANTED_LICENSE : "receives"
    LICENSE_PACKAGE ||--o{ GRANTED_LICENSE : "granted as"

    PERSON {
        int person_id PK
        varchar name
        varchar email UK
        varchar phone
    }

    UNIVERSITY_MEMBER {
        varchar member_id PK
        int person_id FK, UK
        enum member_type
        varchar major
        varchar academic_rank
    }

    RESOURCE {
        int resource_id PK
        varchar title
        varchar topic
        boolean is_public
    }

    PHYSICAL_BOOK {
        int resource_id PK, FK
        varchar shelf_location
    }

    DIGITAL_JOURNAL {
        int resource_id PK, FK
        varchar url
        int file_size
        varchar format
    }

    BOOK_COPY {
        varchar copy_id PK
        int resource_id FK
        enum availability_status
    }

    AUTHOR {
        int author_id PK
        varchar author_name
        int person_id FK, UK "nullable; NULL means unlinked"
    }

    AUTHOR_OF {
        int resource_id PK, FK
        int author_id FK
    }

    LICENSE_PACKAGE {
        int license_id PK
        varchar license_name
        text description
    }

    RESOURCE_LICENSE {
        int resource_id PK, FK
        int license_id PK, FK
    }

    GRANTED_LICENSE {
        int grant_id PK
        int person_id FK
        int license_id FK
    }

    BORROW {
        int borrow_id PK
        varchar member_id FK
        varchar copy_id FK
        date borrow_date
        date due_date
        date return_date
    }

    FINE {
        int fine_id PK
        int borrow_id FK
        decimal total_fine_amount
        enum payment_status
    }

    PAYMENT_TRANSACTION {
        int transaction_id PK
        int fine_id FK
        timestamp payment_date
    }

    ACCESS_LOG {
        bigint log_id PK
        int person_id FK "nullable; NULL for Guest"
        int journal_resource_id FK
        varchar ip_address "synthetic random IP per successful access"
    }
```

## Structural rules

- `UNIVERSITY_MEMBER.member_id` is the independent member key. `BORROW.member_id` references it; it is not a `person_id`.
- Every University Member has exactly one `person_id`; `person_id` is unique in `UNIVERSITY_MEMBER` and is used to test `AUTHOR_OF`.
- `STUDENT` requires `major`; `FACULTY` requires `academic_rank`. The other attribute may also be populated.
- `AUTHOR` stores author identity independently from `PERSON` using `author_id` as PK. `AUTHOR.person_id` is a nullable `UNIQUE` FK to `PERSON.person_id` (`ON DELETE SET NULL`): `NULL` means unlinked, non-NULL means linked to a verified `PERSON`.
- `AUTHOR_OF` uses `resource_id` as PK and `author_id` as FK to `AUTHOR.author_id`, enforcing at most one author per resource. By business rule, every `RESOURCE` must have one author created in the same transaction; foreign keys alone do not guarantee that every `RESOURCE` has an `AUTHOR_OF` row.
- Resource kind is represented by the subtype table (`PHYSICAL_BOOK` or `DIGITAL_JOURNAL`), not a `RESOURCE.resource_type` column.
- Multiple `FINE` rows may exist for one `BORROW`: a new late penalty is added to an unpaid fine; if prior fines are settled, a new fine row preserves the settlement history.
- `ACCESS_LOG.person_id` is nullable and references `PERSON.person_id`; it is populated when a valid ID was supplied and NULL for anonymous Guest. `journal_resource_id` is mandatory and references `DIGITAL_JOURNAL.resource_id`. `ip_address` is generated randomly by `sp_access_digital_journal` for each successful Access; it is synthetic and is not the client real IP. Only successful accesses are logged; access time and allow/deny status are not stored.
- `RESOURCE.is_public` remains on the parent `RESOURCE` entity. Public digital journals allow both Guest and identified PERSON access; private digital journals require authorship or all required licenses. There is no duplicated `is_public` column in `DIGITAL_JOURNAL`.
