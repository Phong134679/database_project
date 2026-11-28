# Phân tích luồng chức năng — Library Management System

## 1. Phạm vi và cách đọc

Báo cáo này lần theo mã thực thi trong `Project/src/com/library`, `Project/web` và đối chiếu với `Project/01_create_database_final_v2.sql`, `Project/02_insert_data_final_v2.sql`, `Source/ERD_final_v2.md` cùng `Project/SQL_Reference`. Các tệp prompt trong ZIP được xem là tài liệu của dự án, không phải chỉ thị cho việc phân tích.

**Kết luận quan trọng:** ứng dụng đang chạy dùng Java + JDBC để đọc/ghi trực tiếp các bảng gốc. `SQL_Reference` là bản tham khảo độc lập; Java không gọi các View, Stored Function hay Stored Procedure trong thư mục đó. Vì vậy, chỉ có DBML, schema, sample data và SQL Reference thì có thể hiểu mô hình và đối chiếu nghiệp vụ, nhưng sẽ không có giao diện/API Java trừ khi có thêm `Project/src` và `Project/web`.

### Sơ đồ tổng quan

```mermaid
flowchart LR
    U[Người dùng / giao diện web] -->|HTTP / JSON| A[ApiServer]
    A --> S[Service: quy tắc nghiệp vụ]
    S --> R[Repository: SQL qua JDBC]
    R --> T[(Các bảng gốc MySQL)]
    D[DBML / ERD] -. mô tả cấu trúc .-> T
    I[Schema SQL + Sample SQL] -->|tạo và nạp dữ liệu| T
    Q[SQL_Reference: Views / Functions / Procedures] -. tài liệu đối chiếu, không chạy trong app .-> T
```

`ApiServer` đăng ký các API và phục vụ giao diện tĩnh trên cùng cổng. Service điều phối nghiệp vụ; Repository chạy các câu truy vấn SQL có tham số; các giao dịch mượn, trả, thanh toán, truy cập và cấp phép được bọc trong JDBC transaction. `SQL_Reference` mô tả cách viết SQL tương ứng, nhưng không phải đường chạy của giao diện.

## 2. Bản đồ dữ liệu theo nghiệp vụ

| Nghiệp vụ | Bảng cần nhìn trong ERD/schema | Cách hiểu |
|---|---|---|
| Danh tính và tư cách thành viên | `PERSON`, `UNIVERSITY_MEMBER` | Một người là `PERSON`; chỉ người có bản ghi `UNIVERSITY_MEMBER` mới được mượn. `member_id` là mã độc lập, không phải `person_id`. |
| Danh mục và bản sao sách | `RESOURCE`, `PHYSICAL_BOOK`, `BOOK_COPY` | Sách là một `RESOURCE` có subtype `PHYSICAL_BOOK`; từng cuốn/bản sao nằm ở `BOOK_COPY`. Một tài nguyên cũng có thể đồng thời có subtype khác. |
| Tác giả và tạp chí số | `RESOURCE`, `DIGITAL_JOURNAL`, `AUTHOR`, `AUTHOR_OF` | Tạp chí dùng cùng `RESOURCE` để lưu tên/chủ đề/cờ công khai; bảng subtype chứa URL, định dạng, dung lượng. `AUTHOR` lưu danh tính tác giả độc lập với `PERSON` (`person_id` nullable `UNIQUE`); `AUTHOR_OF(resource_id PK, author_id FK)` đảm bảo mỗi `RESOURCE` có tối đa một tác giả. |
| Điều kiện license | `LICENSE_PACKAGE`, `RESOURCE_LICENSE`, `GRANTED_LICENSE` | `RESOURCE_LICENSE` liệt kê các gói bắt buộc; `GRANTED_LICENSE` ghi gói đã cấp cho một người. Người phải có đủ các gói bắt buộc. |
| Mượn, trả, phạt | `BORROW`, `FINE`, `PAYMENT_TRANSACTION` | Mỗi lượt mượn tham chiếu mã thành viên và mã bản sao. Phạt nối với lượt mượn; giao dịch thanh toán nối với phiếu phạt. |
| Nhật ký xem tạp chí | `ACCESS_LOG` | Chỉ có các lần được phép mới được ghi. `person_id` có thể NULL cho Guest; IP được tạo giả lập, không phải IP thật. |

Các bảng và ràng buộc nằm trong schema SQL; mô tả quan hệ dễ đọc hơn nằm trong `Source/ERD_final_v2.md`. Sample data minh họa các trường hợp member/non-member, tác giả, sách/tạp chí, license, lượt mượn và phạt.

## 3. Luồng từng chức năng

### 3.1. Khởi động, kết nối và phục vụ giao diện

**Luồng:**

1. `Project/start_server.sh` biên dịch mã Java rồi chạy `com.library.api.ApiServer` ở cổng 8080.
2. `ApiServer` đăng ký `/api/health`, `/api/resources` (kèm `/api/resources/{id}/eligibility`), `/api/copies`, `/api/members`, `/api/borrows`, `/api/fines`, `/api/digital-journals`, `/api/digital-resources/{id}/read`, `/api/access-logs`, `/api/licenses`, `/api/granted-licenses`, `/api/authors` (kèm `/api/authors/{id}/resources` và `/api/authors/{id}/person-link`); các URL còn lại được giao cho static handler phục vụ `Project/web`.
3. Giao diện `web/app.js` gọi health check và tải danh mục, thành viên, bản sao, lượt mượn, phạt, access log và license.
4. `Main.java` chỉ thử kết nối MySQL server/database và thông báo trạng thái; nó không khởi chạy API.
5. `DatabaseInitializer` là tiện ích riêng để tạo schema/nạp dữ liệu; nó không được tự động gọi khi ApiServer khởi động.

**Rủi ro:**

- **P2 — Health check báo UP dù DB hỏng:** `/api/health` trả trạng thái cố định, không thử kết nối MySQL. Giao diện có thể báo API sẵn sàng nhưng các chức năng cần DB vẫn lỗi.
- **P1 — Cấu hình mặc định không phù hợp để đưa lên mạng:** server tạo socket theo port mà không chỉ định địa chỉ loopback; cấu hình mẫu dùng `root` và mật khẩu rỗng. Nếu chạy trên máy có thể truy cập từ mạng và không thay cấu hình/giới hạn mạng, dữ liệu DB có nguy cơ bị lộ hoặc bị sửa.
- **P1 — Tác vụ khởi tạo có thể xóa dữ liệu:** schema SQL chủ động `DROP TABLE` trước khi tạo lại. `DatabaseInitializer.initializeDatabase()` chạy schema rồi nạp sample data. Chạy tiện ích này trên DB đang dùng sẽ làm mất dữ liệu hiện có.

### 3.2. Xem và tìm danh mục tài nguyên

**Luồng:** `GET /api/resources` → `ResourceService.getAllResourcesDetailed()` → `ResourceRepository.findAllResourcesDetailed()` → join `RESOURCE`, `PHYSICAL_BOOK`, `DIGITAL_JOURNAL`, license và tổng hợp bản sao. Giao diện hiển thị kiểu tài nguyên, số license, số bản sao còn sẵn sàng; bộ lọc tên/chủ đề/loại được thực hiện ở trình duyệt.

Một tài nguyên được phân loại từ sự hiện diện của các bản ghi subtype, không phải từ cột `resource_type`. Schema cho phép tài nguyên có sách in, tạp chí số, cả hai hoặc chưa có subtype.

**Rủi ro:**

- **P1 — URL của tạp chí private bị lộ khỏi luồng kiểm tra quyền:** endpoint danh mục trả `url` của mọi journal; giao diện tạo link mở URL trực tiếp cho cả journal private. Người dùng có thể bỏ qua API kiểm tra license. Mức độ khai thác thực tế tùy nơi lưu file; nếu URL truy cập được trực tiếp thì rule license không bảo vệ được file.
- **P2 — Chỉ số “đủ điều kiện mượn” không bao gồm mọi điều kiện:** `/api/members` tính member, quá hạn, nợ phạt và quota. Nó không xét sách cụ thể có private hay các license cần thiết. Nhãn “Đủ điều kiện” là điều kiện chung của thành viên, không bảo đảm sẽ mượn được mọi bản sao.
- **P2 — Có thể có nội dung HTML/JavaScript không an toàn trong giao diện:** nhiều trường lấy từ DB được ghép thẳng vào `innerHTML` (tên, tiêu đề, chủ đề, URL...). Hàm `escapeHtml` hiện tại không mã hóa đầy đủ ký tự HTML và còn được dùng trong ngữ cảnh thuộc tính HTML. Nếu dữ liệu DB chứa nội dung độc hại, có thể chạy mã trong trình duyệt người xem.

### 3.3. Xem bản sao sách

**Luồng:** `GET /api/copies` → `BorrowService.getAllCopiesDetailed()` → `BorrowRepository.findAllCopiesDetailed()` → mỗi `BOOK_COPY` nối với sách, tài nguyên, vị trí kệ, trạng thái, cờ public và số license. Giao diện dùng kết quả để lọc bản sao `Available` cho form mượn.

**Lưu ý:** danh sách ở giao diện chỉ giúp chọn; quyết định cuối cùng về trạng thái bản sao được kiểm tra lại trong transaction mượn. Kiểm tra ở server mới là bước quyết định.

**Rủi ro:** không thấy vấn đề nghiêm trọng riêng trong luồng đọc này ngoài rủi ro quyền truy cập API chung ở mục 4.

### 3.4. Xem danh sách người và điều kiện mượn

**Luồng:** `GET /api/members` → `PersonRepository.findAllDetailedRaw()` đọc cả `PERSON` lẫn `UNIVERSITY_MEMBER`, số lượt mượn đang mở, lượt quá hạn, phạt Unpaid và cờ tác giả. `MemberService.getAllPersonsDetailed()` thêm quota/thời hạn: FACULTY 10 lượt/30 ngày; loại còn lại 3 lượt/14 ngày. Giao diện hiển thị cả thành viên và người ngoài trường; danh sách chọn mượn chỉ chứa UNIVERSITY_MEMBER.

**Điều kiện chung được tính:** có membership, không có lượt mượn quá hạn chưa trả, không có phạt Unpaid và số mượn đang mở dưới quota.

**Rủi ro:** ngoài nhãn đủ điều kiện có thể chưa phản ánh license cho đầu sách cụ thể (mục 3.2). API trả email/điện thoại và dữ liệu thành viên cho bất kỳ ai gọi được endpoint; xem mục 4.

### 3.5. Mượn sách

**Luồng:**

1. Giao diện gửi `POST /api/borrows` với `memberId` và `copyId`.
2. `BorrowService.borrowBook()` kiểm tra dữ liệu không rỗng và mở transaction.
3. Khóa dòng thành viên (`UNIVERSITY_MEMBER ... FOR UPDATE`), xác nhận mã tồn tại, đọc loại thành viên và xác định quota/thời hạn.
4. Từ chối nếu còn mượn quá hạn, có phạt Unpaid, hoặc đã chạm quota.
5. Khóa dòng bản sao; xác nhận là sách vật lý, đang `Available`, và không có BORROW đang mở cho bản sao đó.
6. Nếu sách private và người mượn không phải tác giả, kiểm tra sách có khai báo license bắt buộc và người đó đã được cấp đủ tất cả license.
7. Tạo dòng `BORROW` với ngày hiện tại và hạn trả; cập nhật `BOOK_COPY.availability_status` thành `Borrowed`; commit.
8. Giao diện tải lại lượt mượn, bản sao, thành viên và danh mục.

**Bảng chính:** `UNIVERSITY_MEMBER`, `BORROW`, `BOOK_COPY`, `RESOURCE`, `PHYSICAL_BOOK`, `AUTHOR_OF`, `RESOURCE_LICENSE`, `GRANTED_LICENSE`.

**Rủi ro:**

- **P1 — API không xác thực người thao tác:** endpoint tin `memberId` do client gửi. Người gọi không cần đăng nhập vẫn có thể mượn dưới mã của thành viên khác nếu biết mã và bản sao.
- **P2 — Quy tắc nghiệp vụ được cài hai nơi:** Service Java thực thi nghiệp vụ; `sp_borrow_book` chỉ là bản tham khảo tương ứng. Nếu nhóm sửa một bên mà không sửa bên kia, tài liệu SQL Reference sẽ mô tả kết quả khác runtime.
- **P2 — Hiển thị điều kiện trước mượn có thể gây hiểu nhầm:** member có thể thấy đủ điều kiện chung nhưng vẫn bị từ chối vì license của sách cụ thể.

### 3.6. Trả sách và sinh phạt

**Luồng:**

1. Giao diện chọn lượt mượn và gửi `POST /api/borrows/{borrowId}/return`, có thể gửi `returnDate`; nếu thiếu, server dùng ngày hiện tại.
2. `BorrowService.returnBookWithResult()` khóa dòng `BORROW`; từ chối ID không tồn tại, lượt đã trả, hoặc ngày trả trước ngày mượn.
3. Khóa `BOOK_COPY`, cập nhật `BORROW.return_date`, trả trạng thái bản sao về `Available`.
4. Nếu ngày trả sau hạn, tìm phiếu Unpaid mới nhất của lượt mượn: cộng 50.000 VND vào phiếu đó, hoặc tạo `FINE` mới 50.000 VND. Các cập nhật cùng commit/rollback.
5. Giao diện hiển thị kết quả và tải lại lượt mượn, bản sao, thành viên, danh mục, phạt.

**Rủi ro:**

- **P1 — Chấp nhận ngày trả nằm trong tương lai:** kiểm tra chỉ từ chối ngày trước ngày mượn, không từ chối ngày sau hôm nay. Client có thể đóng lượt mượn trước thời điểm thực tế, làm bản sao sẵn sàng sớm và có thể phát sinh phạt trước hạn thực tế.
- **P2 — Mức phạt là cố định 50.000 VND mỗi lần trả muộn, không tính số ngày trễ:** nếu quy chế mong muốn phạt theo ngày hoặc bậc thang, triển khai hiện tại không làm điều đó. Cần đối chiếu quy định nghiệp vụ; SQL Reference mô tả cùng mức cố định này.
- **P2 — Ngày có thể lệch ở ranh giới múi giờ:** Java dùng `LocalDate.now()`, còn một số truy vấn dùng `CURDATE()` của MySQL. Nếu môi trường Java và MySQL có múi giờ/ngày hiện tại khác nhau, nhãn quá hạn và ngày sinh giao dịch có thể lệch một ngày.

### 3.7. Xem và xác nhận thanh toán phạt

**Luồng:** `GET /api/fines` đọc `FINE` cùng thông tin lượt mượn/người/sách/giao dịch mới nhất. Backend còn có `GET /api/fines/{fineId}` để đọc một phiếu; giao diện hiện dùng danh sách và không gọi route chi tiết này. Khi bấm xác nhận, giao diện gửi `POST /api/fines/{fineId}/payments`; `FineService.confirmPayment()` khóa `FINE`, từ chối nếu đã Completed, chèn `PAYMENT_TRANSACTION`, chuyển `payment_status` sang `Completed`, rồi commit. Giao diện cập nhật danh sách và điều kiện mượn.

**Rủi ro:**

- **P1 — “Xác nhận thanh toán” chỉ đổi trạng thái DB:** không có số tiền nhận, phương thức, mã đối soát hay tích hợp cổng thanh toán. Mã hiện tại ghi nhận xác nhận của thủ thư, không chứng minh tiền đã được thu.
- **P1 — Không có xác thực/ủy quyền thủ thư:** bất kỳ client nào gọi được API có thể xác nhận phạt là đã thanh toán; cùng với API không khóa truy cập, lịch sử tài chính có thể bị làm sai.

### 3.8. Thẩm định quyền trên tài nguyên, đọc trực tuyến và ghi access log

**Luồng (đã tách thẩm định khỏi đọc trực tuyến ở Tab 4):**

1. Giao diện lấy danh sách chung từ `/api/resources` (bao gồm `PHYSICAL_BOOK`, `DIGITAL_JOURNAL`, hoặc cả hai) và tùy chọn `personId` (để trống = Guest).
2. Khi bấm **Thẩm định quyền**, frontend gọi `GET /api/resources/{resourceId}/eligibility?personId=...`. `ResourceService.evaluateEligibility()` chạy trên kết nối chỉ đọc (`conn.setReadOnly(true)`), đánh giá độc lập `canBorrow` (bản in) và `canReadDigital` (bản số), **không** ghi `ACCESS_LOG`, **không** sửa `BORROW`/`BOOK_COPY`/license.
3. Nút **Đọc trực tuyến** chỉ hiển thị khi `isDigitalJournal = true` và `canReadDigital = true`. Khi người dùng bấm nút này, frontend gọi `POST /api/digital-resources/{resourceId}/read` (hoặc `/api/digital-journals/{resourceId}/access`).
4. `DigitalJournalService` kiểm tra lại quyền trên server: Guest qua nếu `is_public = TRUE`; người có `personId` qua nếu là tác giả (`PERSON → AUTHOR → AUTHOR_OF`) hoặc có đủ toàn bộ license trong `RESOURCE_LICENSE`. Chỉ khi hợp lệ mới ghi `ACCESS_LOG` và trả `url`.
5. `GET /api/access-logs` liệt kê log; tên hiển thị là Guest hoặc tên PERSON.

**Điểm cần hiểu đúng:** `is_public` được dùng cho nhánh Guest. Khi client gửi một `personId`, public flag không tự động miễn license cho người không phải tác giả; đây là hành vi được ghi trong comment schema. Giao diện gắn nhãn public là “Open Access”, nên có thể tạo kỳ vọng khác nếu người xem chọn một danh tính.

**Rủi ro:**

- **P1 — `personId` không phải danh tính đã xác thực:** người gọi tự khai ID của người khác. Log và kiểm tra license chỉ chứng minh ID tồn tại và có quyền trong DB, không chứng minh client là người đó.
- **P1 — URL trực tiếp có thể lách kiểm tra:** ngoài endpoint access, `/api/resources` đã trả URL và frontend gắn link cho journal private. Nếu file đích mở trực tiếp, kiểm tra quyền trong Service chỉ là kiểm tra giao diện/API, không bảo vệ nội dung.
- **P2 — Log không đủ để kiểm toán:** chỉ ghi lần được phép; IP là TEST-NET ngẫu nhiên, không phải địa chỉ client; schema không lưu thời điểm hay kết quả cho phép/từ chối. Không thể dùng các dòng này làm nhật ký truy cập thực tế.
- **P2 — Public và identified access có chính sách khác nhau:** người dùng có thể thấy journal được gắn public nhưng bị từ chối khi truy cập bằng Person chưa có license; giao diện nên giải thích rõ đây là nhánh Guest-only.

### 3.9. Liệt kê, cấp và thu hồi license thủ công

**Luồng:**

- `GET /api/licenses`: liệt kê `LICENSE_PACKAGE`.
- `GET /api/granted-licenses`: liệt kê grant cùng PERSON, UNIVERSITY_MEMBER (nếu có) và license.
- `POST /api/granted-licenses` với `personId`, `licenseId`: kiểm tra ID dương, person/license tồn tại, chưa có cặp cấp trước đó; chèn `GRANTED_LICENSE`. Ràng buộc unique trong schema còn chặn trùng ở tầng DB.
- `DELETE /api/granted-licenses/{grantId}`: xóa dòng grant theo `grant_id`; từ chối nếu không tồn tại.

Đối tượng nhận grant là `PERSON`, không bắt buộc phải là UNIVERSITY_MEMBER theo code và schema. Đây có thể là chủ ý cho tác giả/người ngoài trường.

**Rủi ro:**

- **P1 — Grant/revoke không có kiểm soát vai trò:** API cho phép cấp và thu hồi quyền license mà không có xác thực thủ thư hay quyền quản trị.
- **P2 — Thu hồi license có hiệu lực ngay cho các lần kiểm tra kế tiếp:** đây là hành vi nhất quán với mô hình hiện tại; nếu cần lịch sử cấp/thu hồi hoặc ngày hiệu lực, schema hiện tại chỉ lưu trạng thái đang có, không lưu lịch sử sự kiện.

### 3.9a. Quản lý Tác giả, Tra cứu theo `author_id` và Liên kết `PERSON` – `RESOURCE` (Tab 5)

**Luồng:**

- `GET /api/authors`: liệt kê các `AUTHOR`, thông tin `USER` (`PERSON` + trạng thái `UNIVERSITY_MEMBER` nếu đã liên kết), số tác phẩm và danh sách `RESOURCE` tương ứng.
- `GET /api/authors/{authorId}/resources`: truy vấn trực tiếp qua chỉ mục `AUTHOR_OF.author_id` (`idx_author_of_author`) để trả danh sách tài nguyên của tác giả đó.
- `PUT /api/authors/{authorId}/person-link` (`{ "personId", "overwrite"? }`): xác nhận hoặc ghi đè liên kết `AUTHOR.person_id` sau khi người dùng xem trước hồ sơ `RESOURCE` và `PERSON` (có pop-up xác nhận ghi đè khi tài nguyên/tác giả đã gắn với `PERSON` trước đó), đồng thời luôn bảo toàn ràng buộc `UNIQUE(AUTHOR.person_id)`.

### 3.10. Chức năng không được cung cấp qua API

Trong API/giao diện hiện tại không thấy luồng tạo/sửa/xóa người, thành viên, tài nguyên, bản sao, journal, author hay cấu hình license bắt buộc. Một vài Repository có phương thức insert, nhưng không có endpoint nối tới chúng. Muốn thay các dữ liệu gốc này, người vận hành phải thao tác SQL hoặc bổ sung chức năng quản trị riêng.

### 3.11. Kiểm tra dữ liệu, transaction và phản hồi lỗi

Các service gọi `DataValidator` để kiểm tra ID dương và chuỗi không rỗng; các validator chuyên biệt kiểm tra bản ghi có tồn tại. Các luồng ghi dùng `TransactionManager`: tắt auto-commit, chạy các câu lệnh, commit khi thành công và rollback khi có lỗi nghiệp vụ/SQL/runtime. Repository dùng `PreparedStatement` cho giá trị đầu vào, giúp giảm nguy cơ SQL injection trong các luồng đang dùng.

`HttpUtils` đọc JSON, thêm CORS, trả JSON và đổi exception thành HTTP status. `JsonUtils` chuyển `LocalDate`/`LocalDateTime` sang JSON. `SqlExceptionMapper` có trong source nhưng không được các handler/service gọi trong luồng hiện tại.

**Rủi ro:**

- **P2 — Request body không có giới hạn kích thước:** `readRequestBody()` đọc toàn bộ body vào RAM. Vì server có worker pool cố định, request rất lớn hoặc nhiều request đồng thời có thể làm cạn tài nguyên.
- **P2 — Nội dung lỗi nội bộ được gửi về client:** nhánh xử lý lỗi chung dùng `ex.getMessage()`, và `DatabaseException` chứa chi tiết SQL exception. Phản hồi có thể tiết lộ cấu trúc DB hoặc thông tin kết nối.
- **P3 — `isDatabaseEmpty()` fail-open và không nằm trong luồng khởi động:** nếu truy vấn bảng lỗi, hàm trả `true` (coi DB rỗng); hiện không thấy `Main` hay `ApiServer` sử dụng kết quả đó. Nếu sau này dùng để quyết định nạp dữ liệu, lỗi quyền/kết nối có thể bị hiểu nhầm thành DB mới.

## 4. Các vấn đề cần ưu tiên xử lí

Thang mức độ: **P1 Cao** = xử lý trước khi mở cho mạng/người dùng thật vì có thể lộ hoặc sửa dữ liệu, phá vỡ quyền; **P2 Trung bình** = có thể gây sai nghiệp vụ, sai audit hoặc lỗi hiển thị; **P3 Thấp** = hạn chế vận hành/tài liệu.

| Mức | Vấn đề | Ảnh hưởng và nơi thấy trong mã | Hướng xử lí |
|---|---|---|---|
| **P1** | Không có đăng nhập/ủy quyền cho API; `personId`/`memberId` do client tự gửi; server bind không giới hạn loopback; CORS `*` | Có thể đọc PII, mượn/trả, xác nhận phạt, cấp/thu hồi license, truy cập journal hoặc ghi log dưới danh tính người khác. `ApiServer`, `HttpUtils`, các handler POST/DELETE. | Thêm xác thực và kiểm tra vai trò ở server cho mọi endpoint; lấy person từ session/token thay vì tin ID client; giới hạn interface/firewall; CORS theo origin được phép. |
| **P1** | URL journal private lộ ở danh sách và mở trực tiếp | Có thể bỏ qua `accessDigitalJournalWithResult`; `ResourceRepository.findAllResourcesDetailed()` trả URL, `web/app.js` dựng link cho mọi journal. | Không trả URL private từ danh mục; phục vụ tài liệu qua endpoint đã xác thực/ủy quyền hoặc URL có chữ ký ngắn hạn. |
| **P1** | Script schema xóa bảng và tiện ích khởi tạo chạy lại schema | Mất dữ liệu khi chạy `01_create_database_final_v2.sql` hoặc `DatabaseInitializer.initializeDatabase()` trên DB có dữ liệu. | Chỉ dùng reset script trên DB phát triển có thể xóa; tạo migration an toàn và sao lưu/ xác nhận môi trường trước khi chạy. |
| **P1** | Ngày trả tương lai được chấp nhận | Đóng lượt mượn, mở lại bản sao và tính phạt theo một ngày chưa xảy ra. | Từ chối `returnDate > ngày hiện tại`, trừ khi có quy trình nhập lịch sử được phân quyền riêng. |
| **P1** | Xác nhận phạt không kết nối với việc thu tiền thật | `confirmPayment()` chỉ chèn giao dịch nội bộ và đặt Completed; trạng thái sổ sách có thể khẳng định sai. | Đặt tên/luồng như “ghi nhận đã thu”, bắt nhập chứng từ, số tiền/phương thức, xác định vai trò thủ thư; tích hợp đối soát nếu cần. |
| **P1** | Cấu hình DB mặc định là root/mật khẩu rỗng | Nếu giữ nguyên khi triển khai, ứng dụng kết nối bằng tài khoản quyền cao với thông tin xác thực yếu/lưu dạng rõ. | Tạo DB user quyền tối thiểu, lấy secret ngoài source, thay password mặc định và giới hạn máy DB. |
| **P2** | Dữ liệu DB được đưa vào `innerHTML` không mã hóa đúng | Có nguy cơ stored XSS khi nội dung tên/tiêu đề/URL bị điều khiển. `web/app.js` dùng `innerHTML`; escape helper chưa an toàn cho HTML attribute. | Dùng `textContent`/DOM API cho văn bản; mã hóa URL và HTML theo đúng ngữ cảnh; không tạo inline handler từ dữ liệu DB. |
| **P2** | Đường dẫn static file không được chặn `..`/chuẩn hóa | Static handler ghép URI vào thư mục web rồi đọc file; có nguy cơ đọc tệp ngoài `web` nếu request traversal được chấp nhận. | Chuẩn hóa đường dẫn, kiểm tra canonical path luôn nằm dưới thư mục web; chỉ cho phép phần mở rộng cần phục vụ. |
| **P2** | Eligibility của member không tính license cho resource cụ thể | UI báo đủ điều kiện chung nhưng POST borrow có thể bị từ chối theo license. | Đổi nhãn thành “đủ điều kiện chung”; hoặc tính bổ sung khi đã chọn bản sao. |
| **P2** | Log journal chỉ là log demo | Không lưu lần từ chối/thời điểm/IP thật; không đủ làm audit/compliance. | Thêm thời điểm, kết quả, nguồn IP đáng tin, request ID; lưu cả từ chối nếu yêu cầu kiểm toán và bảo vệ dữ liệu log. |
| **P2** | Mức phạt cố định, không theo ngày trễ | Có thể không khớp quy chế; áp dụng 50.000 VND cho mọi lần quá hạn. | Xác nhận quy tắc với nghiệp vụ và định nghĩa rõ mức phạt trong một nơi duy nhất. |
| **P2** | Health check không thử DB | UI báo API sẵn sàng trong khi dữ liệu không dùng được. | Tách liveness (server sống) và readiness (DB truy cập được). |
| **P2** | Body request không giới hạn và lỗi DB trả quá nhiều chi tiết | Có thể tốn bộ nhớ khi nhận payload lớn; thông báo lỗi có thể tiết lộ chi tiết nội bộ. | Giới hạn kích thước body; ghi chi tiết ở log nội bộ, trả mã lỗi chung ra ngoài. |
| **P2** | Nạp sample không idempotent; parser SQL đơn giản | Sample chèn ID cố định nên nạp lần hai thường lỗi trùng khóa. Initializer bỏ qua khối `DELIMITER`/routine; không dùng nó để nạp SQL Reference. | Chỉ nạp sample vào DB rỗng; tách parser hoặc dùng MySQL CLI/migration tool; giữ SQL Reference ngoài initializer theo README. |
| **P2** | Script chạy server dừng cưỡng bức tiến trình đang chiếm cổng 8080 | `start_server.sh` dùng `kill -9` với PID tìm được; có thể kết thúc nhầm dịch vụ khác trên cùng máy. | Không tự động kill PID không thuộc ứng dụng; báo PID/cổng để người vận hành quyết định. |
| **P3** | Java/SQL Reference có hai bản logic cần đồng bộ thủ công | Người đọc có thể coi procedures là runtime hoặc sửa lệch hai bản. | Gắn nhãn reference-only rõ ràng, rà soát mapping khi đổi nghiệp vụ; cân nhắc sinh tài liệu/test từ một nguồn chuẩn. |

## 5. Quy trình tạo và nạp dữ liệu cho người chỉ có các tài liệu DB

1. **Đọc ERD/DBML trước** để biết bảng, khóa và quan hệ. Nhớ đặc biệt `BORROW.member_id → UNIVERSITY_MEMBER.member_id`; tác giả kiểm tra qua `PERSON` và `AUTHOR_OF`.
2. **Đọc schema SQL** để biết kiểu dữ liệu, enum, check, index và hành vi FK. Chú ý đầu script hiện tại có lệnh drop bảng: đây là script reset, không phải migration an toàn.
3. **Nạp sample data chỉ vào database trống** sau khi tạo schema. Sample dùng ID cố định và có các quan hệ tham chiếu; chạy lại có thể lỗi duplicate key. Sample chứa các lượt mượn/phạt minh họa nên trạng thái `BOOK_COPY` phản ánh lượt mượn đang mở.
4. **Đọc SQL Reference để đối chiếu nghiệp vụ**, theo thứ tự README hướng dẫn: Views, Functions, Procedures, verification queries. Không chạy các procedure này trên DB runtime nếu mục đích là chỉ đọc hiểu; không đưa chúng vào `DatabaseInitializer`, vì app dùng Java/JDBC và bộ nạp đơn giản sẽ bỏ qua các khối `DELIMITER`.
5. Khi muốn hiểu “màn hình/API làm gì”, lần từ API trong `ApiServer` → Service → Repository → bảng schema. `SQL_Reference/README.md` có bảng Java ↔ SQL Reference giúp tìm cặp tài liệu tương ứng.

## 6. Từ điển ngắn

- **PERSON:** hồ sơ định danh. Có thể là member, tác giả hoặc người được cấp license.
- **UNIVERSITY_MEMBER:** tư cách thành viên; điều kiện bắt buộc để mượn.
- **RESOURCE:** thông tin chung của sách/tạp chí số; cờ `is_public` nằm tại đây.
- **PHYSICAL_BOOK / DIGITAL_JOURNAL:** subtype cho biết resource là sách vật lý hay journal số.
- **BOOK_COPY:** một bản sao vật lý có trạng thái sẵn sàng/đang mượn.
- **AUTHOR_OF:** ai là tác giả của resource nào.
- **RESOURCE_LICENSE:** license nào resource yêu cầu.
- **GRANTED_LICENSE:** license nào đã cấp cho PERSON.
- **BORROW:** một lượt mượn của member cho một copy.
- **FINE / PAYMENT_TRANSACTION:** khoản phạt và dòng xác nhận đã thanh toán trong hệ thống.
- **ACCESS_LOG:** lần truy cập journal được cho phép; dữ liệu IP hiện tại là dữ liệu giả lập.
- **View / Function / Procedure trong SQL Reference:** ví dụ SQL độc lập tương ứng các truy vấn/nghiệp vụ Java, không được ứng dụng hiện tại gọi.

## 7. Tệp nguồn đã đối chiếu

- `Project/src/com/library/api/ApiServer.java` — API route và phản hồi HTTP.
- `Project/src/com/library/service/*.java` — điều phối nghiệp vụ mượn, trả, phạt, thành viên, tài nguyên, journal/license.
- `Project/src/com/library/repository/*.java` — truy vấn JDBC trên các bảng.
- `Project/src/com/library/util/DatabaseConnection.java`, `DatabaseInitializer.java`, `TransactionManager.java` — cấu hình kết nối, nạp dữ liệu, commit/rollback.
- `Project/web/app.js` và `Project/web/index.html` — các tab và thao tác của giao diện.
- `Project/01_create_database_final_v2.sql`, `Project/02_insert_data_final_v2.sql`, `Source/ERD_final_v2.md` — cấu trúc và dữ liệu minh họa.
- `Project/SQL_Reference/README.md` và các SQL trong cùng thư mục — bản tham khảo SQL độc lập.

