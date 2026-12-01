# BCNF Audit — Library Management System & Open Repository (Sau tái cấu trúc tác giả)

Tài liệu này kiểm chứng chuẩn Boyce-Codd Normal Form (BCNF) cho toàn bộ 15 quan hệ trong schema [01_create_database_final_v2.sql](../Project/01_create_database_final_v2.sql) và [ERD_final_v2.md](ERD_final_v2.md) sau khi tách thực thể `AUTHOR` độc lập với `PERSON` và chuẩn hóa `AUTHOR_OF` để mỗi `RESOURCE` có tối đa một tác giả.

## Tiêu chuẩn đánh giá BCNF

Một quan hệ $R$ đạt chuẩn **BCNF** khi và chỉ khi với mọi phụ thuộc hàm không tầm thường $X \rightarrow Y$ (tức $Y \nsubseteq X$) thỏa mãn trên $R$, $X$ phải là một **siêu khóa (superkey)** của $R$.

---

## Phân tích từng quan hệ (15 bảng)

| # | Quan hệ & Thuộc tính | Khóa chính (PK) & Khóa ứng viên / Duy nhất | Phụ thuộc hàm không tầm thường ($X \rightarrow Y$) | Đánh giá BCNF |
| :--- | :--- | :--- | :--- | :--- |
| 1 | `PERSON(person_id, name, email, phone)` | PK: `{person_id}`<br>UK: `{email}` (nullable UNIQUE) | `person_id → name, email, phone`<br>`email → person_id, name, phone` (khi `email IS NOT NULL`) | **Đạt BCNF**: Mọi vế trái (`{person_id}`, `{email}`) đều là siêu khóa. |
| 2 | `UNIVERSITY_MEMBER(member_id, person_id, member_type, major, academic_rank)` | PK: `{member_id}`<br>CK/UK: `{person_id}` (NOT NULL UNIQUE) | `member_id → person_id, member_type, major, academic_rank`<br>`person_id → member_id, member_type, major, academic_rank` | **Đạt BCNF**: `{member_id}` và `{person_id}` đều là khóa ứng viên (siêu khóa). `major` và `academic_rank` có thể cùng tồn tại độc lập theo `chk_member_academic_profile`, không có FD từ `member_type`. |
| 3 | `RESOURCE(resource_id, title, topic, is_public)` | PK: `{resource_id}` | `resource_id → title, topic, is_public` | **Đạt BCNF**: Chỉ có khóa chính `{resource_id}` làm vế trái; không lưu `author_id` trùng lặp với `AUTHOR_OF`. |
| 4 | `PHYSICAL_BOOK(resource_id, shelf_location)` | PK: `{resource_id}` | `resource_id → shelf_location` | **Đạt BCNF**: Vế trái duy nhất `{resource_id}` là khóa chính. |
| 5 | `DIGITAL_JOURNAL(resource_id, url, file_size, format)` | PK: `{resource_id}` | `resource_id → url, file_size, format` | **Đạt BCNF**: Vế trái duy nhất `{resource_id}` là khóa chính. |
| 6 | `BOOK_COPY(copy_id, resource_id, availability_status)` | PK: `{copy_id}` | `copy_id → resource_id, availability_status` | **Đạt BCNF**: Vế trái duy nhất `{copy_id}` là khóa chính. |
| 7 | `LICENSE_PACKAGE(license_id, license_name, description)` | PK: `{license_id}` | `license_id → license_name, description` | **Đạt BCNF**: Vế trái duy nhất `{license_id}` là khóa chính. |
| 8 | `GRANTED_LICENSE(grant_id, person_id, license_id)` | PK: `{grant_id}`<br>CK/UK: `{person_id, license_id}` (`uq_granted_person_license`) | `grant_id → person_id, license_id`<br>`{person_id, license_id} → grant_id` | **Đạt BCNF**: Cả `{grant_id}` và `{person_id, license_id}` đều là khóa ứng viên (siêu khóa). |
| 9 | `RESOURCE_LICENSE(resource_id, license_id)` | PK: `{resource_id, license_id}` | Không có phụ thuộc hàm không tầm thường (quan hệ toàn khóa). | **Đạt BCNF**: Mọi quan hệ chỉ gồm khóa chính kép đều đạt BCNF. |
| 10 | `AUTHOR(author_id, author_name, person_id)` | PK: `{author_id}`<br>UK: `{person_id}` (nullable UNIQUE) | `author_id → author_name, person_id`<br>`person_id → author_id, author_name` (khi `person_id IS NOT NULL`) | **Đạt BCNF**: `author_id` là khóa chính; `person_id` (khi khác `NULL`) có ràng buộc `UNIQUE` nên là siêu khóa. `author_name` là tên hiển thị tác giả thuộc về `AUTHOR` (tồn tại độc lập kể cả khi `person_id IS NULL`), không suy diễn bắc cầu từ `PERSON.name`. |
| 11 | `AUTHOR_OF(resource_id, author_id)` | PK: `{resource_id}` | `resource_id → author_id` | **Đạt BCNF**: `resource_id` là khóa chính, bảo đảm mỗi `RESOURCE` có tối đa một `AUTHOR`. Không có FD ngược `author_id → resource_id` vì một tác giả có thể sáng tác nhiều tài nguyên. |
| 12 | `BORROW(borrow_id, member_id, copy_id, borrow_date, due_date, return_date)` | PK: `{borrow_id}` | `borrow_id → member_id, copy_id, borrow_date, due_date, return_date` | **Đạt BCNF**: Vế trái duy nhất `{borrow_id}` là khóa chính (`due_date` phụ thuộc vào `member_type` ở bảng `UNIVERSITY_MEMBER` lúc tạo, không có `member_type` trong `BORROW`). |
| 13 | `FINE(fine_id, borrow_id, total_fine_amount, payment_status)` | PK: `{fine_id}` | `fine_id → borrow_id, total_fine_amount, payment_status` | **Đạt BCNF**: Một `borrow_id` có thể có nhiều dòng `FINE` theo quy tắc nghiệp vụ, nên chỉ `{fine_id}` là khóa và là siêu khóa. |
| 14 | `PAYMENT_TRANSACTION(transaction_id, fine_id, payment_date)` | PK: `{transaction_id}` | `transaction_id → fine_id, payment_date` | **Đạt BCNF**: Vế trái duy nhất `{transaction_id}` là khóa chính. |
| 15 | `ACCESS_LOG(log_id, person_id, journal_resource_id, ip_address)` | PK: `{log_id}` | `log_id → person_id, journal_resource_id, ip_address` | **Đạt BCNF**: Vế trái duy nhất `{log_id}` là khóa chính. |

---

## Giả định nghiệp vụ và giới hạn của kết luận

1. **Giới hạn của khóa ngoại đối với tính bắt buộc (Total Participation)**:
   - `AUTHOR_OF` đặt `resource_id` làm `PRIMARY KEY` nên đảm bảo về mặt cấu trúc rằng mỗi `RESOURCE` có **tối đa 1** tác giả.
   - Tuy nhiên, khóa ngoại đơn thuần từ `AUTHOR_OF.resource_id` đến `RESOURCE.resource_id` **không** tự động đảm bảo mọi `RESOURCE` đều có ít nhất 1 dòng trong `AUTHOR_OF`. Quy tắc "mọi resource phải có đúng một tác giả" được đảm bảo ở tầng ứng dụng/transaction khởi tạo `RESOURCE` cùng `AUTHOR_OF` và kiểm tra dữ liệu mẫu.
2. **Xử lý NULL trong ràng buộc UNIQUE**:
   - `PERSON.email` và `AUTHOR.person_id` đều là cột nullable có ràng buộc `UNIQUE`. Trong MySQL/InnoDB, nhiều giá trị `NULL` được phép đồng thời tồn tại mà không vi phạm `UNIQUE`; tính chất siêu khóa áp dụng cho các bộ giá trị khác `NULL`.
3. **Độc lập danh tính `AUTHOR` và `PERSON`**:
   - `AUTHOR.author_name` và `PERSON.name` là hai thuộc tính độc lập (ví dụ tác giả có thể dùng bút danh hoặc chưa liên kết `PERSON`). Việc thay đổi tên ở `PERSON` không tạo phụ thuộc hàm bắc cầu trong `AUTHOR`.
4. **Tính nhất quán dữ liệu mẫu**:
   - Trong [02_insert_data_final_v2.sql](../Project/02_insert_data_final_v2.sql), toàn bộ 14 tài nguyên (`resource_id` 1..14) đều có đúng 1 tác giả trong `AUTHOR_OF`, bao gồm cả các tác giả là thành viên đại học (`UNIVERSITY_MEMBER`), người dùng ngoài trường (`PERSON`), và tác giả độc lập chưa liên kết (`person_id = NULL`).

---

**XÁC NHẬN: CSDL SAU ĐIỀU CHỈNH ĐẠT CHUẨN BCNF.**
