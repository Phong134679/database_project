# Phân tích luồng chức năng có tương tác cơ sở dữ liệu

## 1. Phạm vi và cách đọc

Tài liệu lần theo mã Java trong `Project/src/com/library/service`, `repository`, `util`, rồi đối chiếu với schema SQL, dữ liệu mẫu, ERD và SQL Reference. Phần API và giao diện web không nằm trong phạm vi phân tích.

Trong ZIP không có tệp `.dbml`. Gói có `Source/ERD_final_v2.md` với sơ đồ Mermaid và các quy tắc cấu trúc; phần tạo bảng thực tế nằm ở `Project/01_create_database_final_v2.sql`. Vì vậy, khi thông tin khác nhau, nên dùng schema SQL để xác định kiểu cột, khóa, CHECK và hành vi khóa ngoại.

Các tài liệu trong `Prompts/` là tài liệu dự án được đóng gói. Chúng được xem như tài liệu tham khảo về dự án, không phải yêu cầu chỉ đạo cho bản phân tích này.

## 2. Hình dung đường đi từ nghiệp vụ tới bảng

Khi một thao tác nghiệp vụ cần thay đổi dữ liệu, Service kiểm tra quy tắc, Repository gửi SQL có tham số qua JDBC, rồi TransactionManager commit hoặc rollback. Các thao tác đọc cũng đi qua Repository nhưng phần tính toán như quota, trạng thái quá hạn và nhãn đủ điều kiện có thể được tính ở Java sau khi đọc bảng.

~~~mermaid
flowchart LR
    F[Thao tác nghiệp vụ] --> S[Java Service]
    S --> R[Java Repository: SQL/JDBC]
    R --> DB[(14 bảng MySQL)]
    S --> T[TransactionManager]
    T --> DB
    E[ERD / DBML nếu có] -. mô tả thực thể và quan hệ .-> DB
    C[Schema SQL] -->|tạo cấu trúc và ràng buộc| DB
    D[Sample SQL] -->|nạp dữ liệu minh họa| DB
    Q[SQL Reference] -. bản SQL độc lập để đối chiếu .-> DB
~~~

### Vai trò của từng bộ tài liệu

- **ERD/DBML** cho biết các thực thể và quan hệ. Trong ZIP này chỉ có ERD Markdown, không có DBML.
- **Schema SQL** tạo database, bảng, khóa, enum, chỉ mục, CHECK và hành vi ON DELETE. Đầu file hiện có lệnh xóa toàn bộ bảng trước khi tạo lại.
- **Sample SQL** chèn dữ liệu minh họa theo thứ tự phụ thuộc khóa ngoại. Các ID được ghi cố định để kết quả dễ lặp lại trên database mới.
- **SQL Reference** gồm các View, Function, Procedure và câu truy vấn kiểm tra dùng để học/đối chiếu. Mã Java hiện tại truy vấn trực tiếp các bảng bằng JDBC, không gọi các đối tượng SQL Reference.

## 3. Mô hình dữ liệu theo ngôn ngữ dễ hiểu

| Nhóm | Bảng | Cách hiểu |
|---|---|---|
| Danh tính và tư cách | `PERSON`, `UNIVERSITY_MEMBER` | `PERSON` là người. Chỉ người có dòng tương ứng trong `UNIVERSITY_MEMBER` mới có mã hội viên và được mượn. `member_id` là khóa riêng, khác `person_id`. |
| Tài nguyên và bản sao | `RESOURCE`, `PHYSICAL_BOOK`, `DIGITAL_JOURNAL`, `BOOK_COPY` | `RESOURCE` chứa thông tin chung; các bảng subtype chỉ ra tài nguyên là sách vật lý, tạp chí số hoặc cả hai. Mỗi bản sao sách là một dòng `BOOK_COPY`. |
| Tác giả và quyền | `AUTHOR_OF`, `LICENSE_PACKAGE`, `RESOURCE_LICENSE`, `GRANTED_LICENSE` | `AUTHOR_OF` nối người với tài nguyên họ là tác giả. `RESOURCE_LICENSE` ghi các gói bắt buộc; `GRANTED_LICENSE` ghi các gói đã cấp cho một người. |
| Lưu thông và phạt | `BORROW`, `FINE`, `PAYMENT_TRANSACTION` | `BORROW` nối mã hội viên với mã bản sao. Một lượt trễ có thể có phạt; giao dịch thanh toán nối với phiếu phạt. |
| Nhật ký tạp chí số | `ACCESS_LOG` | Ghi lần truy cập được cho phép. `person_id` để NULL cho Guest. IP hiện tại là địa chỉ giả lập, không phải IP thật. |

Các quan hệ nên nhớ khi đọc SQL:

- `BORROW.member_id → UNIVERSITY_MEMBER.member_id → PERSON.person_id`.
- `BOOK_COPY.resource_id → PHYSICAL_BOOK.resource_id → RESOURCE.resource_id`.
- Tạp chí dùng `DIGITAL_JOURNAL.resource_id → RESOURCE.resource_id`.
- Một tài nguyên có thể có cả hai subtype; dữ liệu mẫu dùng `resource_id = 7` làm ví dụ.
- Loại tài nguyên không nằm trong cột `RESOURCE.resource_type`; chương trình suy ra loại bằng sự hiện diện của bản ghi subtype.

## 4. Luồng khởi tạo database và nạp dữ liệu — F-00

### Tạo database

1. Kết nối lấy cấu hình trong `Project/src/db.properties`; `DatabaseConnection` mở kết nối tới MySQL và tới database `library_db`.
2. `Main` chỉ kiểm tra kết nối server và database. Nó không tự tạo bảng hay nạp sample.
3. Khi chạy script schema, script tạo database nếu chưa có, chọn `library_db`, tắt kiểm tra khóa ngoại, xóa 14 bảng cũ theo thứ tự, bật lại kiểm tra khóa ngoại rồi tạo bảng mới.
4. `DatabaseInitializer.initializeDatabase()` cũng chạy schema trước và sample sau. Vì vậy tiện ích này có thể xóa dữ liệu database cũ trước khi nạp bộ sample.

### Nạp sample

Các dòng được chèn theo phụ thuộc: PERSON → UNIVERSITY_MEMBER/RESOURCE/nhóm gói license → subtype và quan hệ → BOOK_COPY → BORROW → FINE → PAYMENT_TRANSACTION. ACCESS_LOG được để trống.

Sample có 10 người, 5 hội viên, 10 tài nguyên, 4 sách vật lý, 7 tạp chí số, 11 bản sao, 3 gói license, 7 quan hệ license bắt buộc, 8 lượt cấp license, 11 quan hệ tác giả, 7 lượt mượn, 2 phiếu phạt và 1 giao dịch thanh toán. Các dòng này được chọn để minh họa người ngoài trường, sách/tạp chí công khai và private, tài nguyên có nhiều license, tác giả được miễn kiểm tra license, sách đang mượn, phạt chưa trả và phạt đã hoàn tất.

**Cách người chỉ cầm schema/sample nên đọc:** schema trả lời “bảng nào chứa dữ liệu và khóa nào nối chúng”; sample trả lời “một tình huống cụ thể được biểu diễn bằng những dòng nào”. Các dòng sample không tự tạo ra nghiệp vụ khi chạy; chúng chỉ dựng trạng thái ban đầu.

## 5. Các luồng đọc dữ liệu

### F-01 — Xem danh mục tài nguyên và bản sao

- `ResourceService.getAllResourcesDetailed()` gọi `ResourceRepository.findAllResourcesDetailed()`.
- Truy vấn lấy `RESOURCE`, nối với `PHYSICAL_BOOK`, `DIGITAL_JOURNAL`, tổng hợp số license bắt buộc từ `RESOURCE_LICENSE`, và tổng hợp số bản sao / số bản sao Available từ `BOOK_COPY`.
- Java suy ra loại là sách, journal, cả hai hoặc UNKNOWN từ subtype.
- Danh sách bản sao chi tiết do `BorrowRepository.findAllCopiesDetailed()` lấy từ `BOOK_COPY` cùng thông tin sách/kệ và số license bắt buộc.

**Điểm cần hiểu:** tổng số bản sao có thể biết từ bảng, nhưng trạng thái Available ở danh mục chỉ là ảnh chụp lúc truy vấn. Khi mượn, chương trình kiểm tra và khóa lại bản sao trong transaction.

### F-02 — Xem người, hội viên và điều kiện mượn chung

- `PersonRepository.findAllDetailedRaw()` đọc `PERSON`, nối `UNIVERSITY_MEMBER`, đếm lượt mượn chưa trả, lượt đang quá hạn và phiếu phạt Unpaid; đồng thời kiểm tra người đó có phải tác giả hay không.
- `MemberService.getAllPersonsDetailed()` bổ sung hạn mức và thời hạn: FACULTY tối đa 10 cuốn/30 ngày; STUDENT tối đa 3 cuốn/14 ngày.
- Đủ điều kiện chung nghĩa là có hội viên, không có sách quá hạn chưa trả, không có phạt Unpaid và còn chỗ trong hạn mức.

Điều kiện chung này chưa tính quyền license của một cuốn cụ thể. License được kiểm tra lại khi có yêu cầu mượn bản sao cụ thể.

### F-03 — Xem lịch sử mượn

- `BorrowRepository.findAllBorrowsDetailedRaw()` nối `BORROW` với hội viên, người, bản sao và tài nguyên; lấy thông tin phiếu phạt mới nhất nếu có.
- `BorrowService.getAllBorrowsDetailed()` tự tính trạng thái:
  - return_date có giá trị → Returned;
  - chưa trả và due_date trước ngày hiện tại → Overdue;
  - trường hợp còn lại → Active.
- Trạng thái này không được lưu thành một cột riêng; nó được suy ra từ các ngày và return_date.

### F-04 — Xem phiếu phạt và giao dịch thanh toán

- `FineRepository.findAllFinesDetailed()` nối `FINE` với lượt mượn, bản sao, hội viên và người.
- Truy vấn bổ sung giao dịch thanh toán mới nhất từ `PAYMENT_TRANSACTION`.
- `PaymentTransactionRepository.findByFineId()` đọc toàn bộ lịch sử giao dịch của một phiếu phạt.

Schema cho phép một phiếu có nhiều dòng giao dịch. Luồng xác nhận hiện tại chỉ tạo một giao dịch khi đổi trạng thái Unpaid sang Completed.

### F-05 — Xem journal, gói license, các lượt cấp license và access log

- Danh sách journal lấy từ `DIGITAL_JOURNAL` nối `RESOURCE`.
- Danh sách gói lấy từ `LICENSE_PACKAGE`; danh sách quyền đã cấp lấy `GRANTED_LICENSE` nối với PERSON và gói.
- Nhật ký truy cập nối `ACCESS_LOG` với PERSON (LEFT JOIN vì Guest không có person_id), RESOURCE và DIGITAL_JOURNAL. Java gắn nhãn Guest nếu person_id là NULL.
- Access log hiện không có thời điểm truy cập, kết quả từ chối hay IP người truy cập thật.

## 6. Các luồng ghi dữ liệu

### F-06 — Mượn sách

`BorrowService.borrowBook(memberId, copyId)` chạy toàn bộ bước sau trong một JDBC transaction:

1. Bỏ khoảng trắng đầu/cuối; khóa dòng hội viên bằng `SELECT ... FOR UPDATE`. Không có dòng UNIVERSITY_MEMBER thì dừng.
2. Tính hạn mức và ngày mượn theo loại hội viên.
3. Dừng nếu hội viên còn lượt mượn quá hạn chưa trả, có phiếu phạt Unpaid, hoặc số lượt chưa trả đã chạm quota.
4. Đọc và khóa bản sao; yêu cầu bản sao tồn tại, là sách vật lý, trạng thái Available và không có BORROW đang mở.
5. Nếu tài nguyên private và người mượn không phải tác giả, yêu cầu tài nguyên đã khai báo license và người đó có đủ tất cả gói bắt buộc.
6. Tạo ngày mượn là ngày hiện tại; hạn trả là ngày mượn cộng 14 hoặc 30 ngày.
7. Chèn dòng `BORROW`, đổi `BOOK_COPY.availability_status` sang Borrowed, rồi commit. Nếu bước nào lỗi, transaction rollback nên hai thay đổi cùng thành công hoặc cùng bị hủy.

**Bảng đọc:** UNIVERSITY_MEMBER, BORROW, FINE, BOOK_COPY, RESOURCE, AUTHOR_OF, RESOURCE_LICENSE, GRANTED_LICENSE.  
**Bảng ghi:** BORROW và BOOK_COPY.

SQL Reference tương đương là `sp_borrow_book`; quota và thời hạn có các hàm `fn_get_borrow_quota`, `fn_get_loan_duration_days`. Java không gọi chúng.

### F-07 — Trả sách và tạo/cộng phạt

`BorrowService.returnBookWithResult(borrowId, returnDate)`:

1. Khóa dòng BORROW; dừng nếu không tìm thấy hoặc đã có return_date.
2. Dùng ngày được truyền vào, nếu không có thì dùng ngày hiện tại. Hiện mã chỉ cấm ngày trả trước ngày mượn.
3. Khóa dòng BOOK_COPY liên quan.
4. Ghi `BORROW.return_date` và đặt bản sao về Available trong cùng transaction.
5. Nếu ngày trả sau due_date, tìm phiếu Unpaid mới nhất của lượt mượn. Nếu có thì cộng 50.000 VND; nếu không thì tạo FINE mới Unpaid với 50.000 VND.
6. Commit tất cả hoặc rollback tất cả.

SQL Reference tương đương là `sp_return_book`. Cả Java và procedure đều đang chấp nhận ngày trả ở tương lai; xem vấn đề F-07 trong tài liệu 2.

### F-08 — Xác nhận phiếu phạt đã thanh toán

`FineService.confirmPayment(fineId)`:

1. Khóa dòng FINE bằng `FOR UPDATE`.
2. Dừng nếu không tìm thấy hoặc đã Completed.
3. Chèn một dòng `PAYMENT_TRANSACTION` với thời điểm hiện tại.
4. Đổi `FINE.payment_status` sang Completed rồi commit.

Khóa dòng FINE giúp hai yêu cầu thanh toán đồng thời không cùng xác nhận thành công. Đây là thao tác ghi nhận trạng thái trong database; nó không tự thu tiền qua dịch vụ bên ngoài.

SQL Reference tương đương là `sp_confirm_fine_payment`.

### F-09 — Kiểm tra quyền truy cập journal và ghi nhật ký

`DigitalJournalService.accessDigitalJournalWithResult(personId, journalResourceId)` chạy trong transaction:

1. Tìm journal trong `DIGITAL_JOURNAL` nối `RESOURCE`; không tìm thấy thì dừng.
2. Nếu personId là NULL (Guest), chỉ cho phép khi `RESOURCE.is_public = TRUE`.
3. Nếu có personId, yêu cầu PERSON tồn tại. Tác giả trong `AUTHOR_OF` được phép; nếu không phải tác giả thì phải có ít nhất một license yêu cầu và sở hữu đủ mọi license đó.
4. Chỉ khi được phép, chèn `ACCESS_LOG` với personId (hoặc NULL), journalResourceId và một IP giả lập thuộc dải TEST-NET. Từ chối thì kết quả được trả ra nhưng không có dòng log.
5. Commit.

SQL Reference tương đương là `sp_access_digital_journal`, dùng cùng hàm kiểm tra license. Trong database hiện tại, journal public cho Guest; đối với người định danh, chương trình vẫn áp dụng nhánh tác giả/license theo quy tắc trong Java.

### F-10 — Cấp và thu hồi license

**Cấp:** `DigitalJournalService.grantLicenseManual(personId, licenseId)` kiểm tra PERSON và LICENSE_PACKAGE tồn tại, kiểm tra chưa có cặp này trong `GRANTED_LICENSE`, rồi chèn dòng mới. Schema có UNIQUE trên cặp (person_id, license_id) để chặn cấp trùng.

**Thu hồi:** có hai cách trong Java: xóa theo cặp person/license hoặc xóa theo grant_id. Sau khi commit, quyền này không còn được tính trong lần kiểm tra license tiếp theo. SQL Reference có `sp_grant_license_manual`, `sp_revoke_license_manual`, `sp_revoke_license_by_grant_id`.

### F-11 — Chỉnh sửa danh mục gốc

Trong Service hiện có các luồng đọc danh mục, người và license package; thao tác thêm PERSON/UNIVERSITY_MEMBER/LICENSE_PACKAGE chỉ thấy ở một số Repository, chưa thấy quy trình Service hoàn chỉnh để tạo/sửa/xóa RESOURCE, subtype, bản sao hoặc cấu hình yêu cầu license. Trong phạm vi mã đọc được, dữ liệu danh mục chủ yếu đến từ script nạp hoặc thao tác SQL có kiểm soát.

## 7. SQL Reference giúp gì cho người chỉ có bộ tài liệu database?

- `01_views_reference.sql`: 8 view tổng hợp danh sách người, tài nguyên, sách/bản sao, journal, lượt mượn, tiền phạt, access log và lượt cấp license.
- `02_functions_reference.sql`: 3 hàm dùng chung: kiểm tra đủ license, tính quota và tính thời hạn mượn.
- `03_procedures_reference.sql`: 7 procedure cho mượn, trả, xác nhận phạt, kiểm tra truy cập journal, cấp license, thu hồi theo cặp và thu hồi theo grant_id.
- `04_verification_queries.sql`: truy vấn chỉ đọc để kiểm tra view, JOIN, subtype và trường NULL.

Đọc thủ tục SQL là cách dễ thấy từng bước thay đổi bảng khi không mở Java. Tuy vậy, các file này không tự chạy chỉ vì schema/sample được tạo. Hãy dùng database thử nghiệm riêng, tạo schema và sample trước, rồi nạp views, functions, procedures theo README. Tránh chọn nhầm database runtime vì schema có lệnh DROP TABLE.


