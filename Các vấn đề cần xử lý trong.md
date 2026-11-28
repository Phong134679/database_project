# Các vấn đề cần xử lý trong luồng database

## 1. Phạm vi và mức độ

Các mục dưới đây đối chiếu trực tiếp luồng đã đánh số trong tài liệu 1 với Java Service/Repository, schema, sample và SQL Reference. Phần API/giao diện không được đánh giá.

- **P1 — Cao:** có thể xóa dữ liệu hoặc ghi nhận trạng thái nghiệp vụ sai nghiêm trọng.
- **P2 — Vừa:** có thể làm lệch dữ liệu, quyền, đối soát hoặc kết quả trong một số đường ghi/điều kiện.
- **P3 — Thấp:** rủi ro vận hành, thiếu chức năng hoặc tài liệu chưa rõ; thường không làm sai một giao dịch hiện tại.

## 2. P1 — Cần xử lý trước khi dùng dữ liệu thật
### P1. F-07 — Ngày trả trong tương lai được chấp nhận

**Hiện trạng:** Java chỉ từ chối ngày trả trước ngày mượn; `sp_return_book` trong SQL Reference cũng chỉ kiểm tra cận dưới.

**Nguy cơ:** nếu ghi ngày trả ở tương lai, BORROW lập tức được xem là đã đóng và BOOK_COPY chuyển thành Available. Một người khác có thể mượn bản sao trước ngày trả được ghi; thống kê lượt đang mượn và tiền phạt cũng sai.

**Nên xử lý:** từ chối ngày trả lớn hơn ngày hiện tại trong cả Java và procedure. Nếu cần nhập lịch sử hoặc sửa dữ liệu, tách thành thao tác quản trị có kiểm soát thay vì dùng luồng trả thông thường.

**Vị trí:** `BorrowService.returnBookWithResult()`; `Project/SQL_Reference/03_procedures_reference.sql`, procedure `sp_return_book`.

## 3. P2 — Nên xử lý để bảo vệ tính đúng của dữ liệu

### P2. F-06/F-07 — Một số quy tắc chỉ được giữ bởi Java, schema chưa khóa quy tắc dữ liệu tương ứng

**Hiện trạng:** Java khóa BOOK_COPY và kiểm tra BORROW đang mở trước khi mượn; khi trả, Java cập nhật BORROW.return_date và BOOK_COPY.availability_status trong cùng transaction. Nhưng schema không ràng buộc mỗi copy chỉ có tối đa một BORROW chưa trả, cũng không ràng buộc trạng thái BOOK_COPY phải khớp với lượt mượn. Schema cũng không ngăn due_date trước borrow_date, return_date trước borrow_date hoặc số tiền phạt âm nếu dữ liệu được ghi trực tiếp.

**Nguy cơ:** SQL thủ công, công cụ khác hoặc script tương lai có thể tạo hai lượt mượn đang mở cho một copy, bản sao Available nhưng vẫn có lượt mượn chưa trả, hoặc ngày/tiền không hợp lệ. Các truy vấn thống kê sẽ không còn phản ánh cùng một trạng thái.

**Nên xử lý:** quyết định quy tắc nào phải được đảm bảo ở mức database. Có thể dùng khóa/unique key thích hợp cho “một lượt đang mở mỗi copy”, CHECK cho thứ tự ngày và số tiền không âm, và chỉ cho phép các procedure/transaction cập nhật đồng bộ trạng thái copy với BORROW. Tạo truy vấn kiểm tra dữ liệu lệch để phát hiện sample hoặc thao tác thủ công sai.

**Vị trí:** schema các bảng BOOK_COPY, BORROW, FINE; `BorrowService.borrowBook()` và `returnBookWithResult()`. Các khóa dòng trong Java bảo vệ đường chạy của Java nhưng không bảo vệ mọi thao tác SQL trực tiếp.

### P2. F-01/F-11 — RESOURCE có thể tồn tại mà không có subtype

**Hiện trạng:** schema cho phép thêm RESOURCE mà không thêm PHYSICAL_BOOK hoặc DIGITAL_JOURNAL. Repository sẽ gắn loại UNKNOWN cho trường hợp này. Schema cũng cho phép một tài nguyên có cả hai subtype.

**Nguy cơ:** dữ liệu danh mục có thể không đại diện cho loại tài liệu nào mà các chức năng hỗ trợ, hoặc người nhập tưởng rằng loại tài nguyên là cột RESOURCE nhưng thực tế phải tạo dòng subtype. Việc có cả hai subtype là có chủ ý và sample resource 7 minh họa điều đó.

**Nên xử lý:** nếu mọi RESOURCE phải có ít nhất một subtype, kiểm tra bằng quy trình nhập dữ liệu/trigger hoặc quản lý subtype theo transaction. Giữ rõ quy tắc cho phép một hoặc cả hai subtype; tạo truy vấn phát hiện RESOURCE chưa có subtype.

### P2. F-11 — Chưa có luồng nghiệp vụ đầy đủ để quản lý dữ liệu danh mục

**Hiện trạng:** Service có các luồng đọc danh mục, người và gói license; một số Repository có insert PERSON, UNIVERSITY_MEMBER hoặc LICENSE_PACKAGE, nhưng không thấy Service hoàn chỉnh cho tạo/sửa/xóa resource, subtype, bản sao hay yêu cầu license.

**Nguy cơ:** nếu muốn thay đổi danh mục qua phần nghiệp vụ hiện tại, người vận hành phải can thiệp trực tiếp bằng SQL hoặc nạp lại sample; dễ bỏ sót bảng liên quan và vi phạm quan hệ.

**Nên xử lý:** nếu nằm trong phạm vi môn học, bổ sung quy trình ghi theo transaction cho từng thực thể liên quan; nếu không, ghi rõ dữ liệu danh mục được quản lý bằng script/SQL quản trị, không phải một chức năng runtime đã hoàn thiện.

## 4. P3 — Cải thiện cách dùng và tài liệu

### P3. F-00/F-Reference — DatabaseInitializer không phải bộ thực thi SQL tổng quát

**Hiện trạng:** `executeSqlScript()` tự cắt comment theo chuỗi `--` và tách lệnh theo dấu chấm phẩy. Khi thấy DELIMITER khác `;`, nó bỏ qua nội dung routine. Điều này phù hợp với schema/sample đơn giản hiện tại nhưng không nạp Stored Procedure/Function trong SQL Reference.

**Nguy cơ:** người đọc có thể tưởng khởi tạo qua Java đã tạo cả View/Function/Procedure, trong khi thực tế các khối DELIMITER bị bỏ qua; parser cũng không hiểu đầy đủ chuỗi SQL có dấu phân cách/comment bên trong.

**Nên xử lý:** giữ SQL Reference ngoài initializer như README đã ghi. Khi cần nạp routine, dùng MySQL CLI hoặc công cụ migration hiểu delimiter thay vì tự phân tích SQL bằng cách tách chuỗi.

