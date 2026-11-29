# Kịch bản kiểm tra với `03_seed_comprehensive.sql`

Seed này nhắm vào các nhánh nghiệp vụ được cài trong service Java. Các ngày của hồ sơ đang mượn được tạo tương đối theo `CURDATE()`, nên trạng thái quá hạn vẫn hoạt động khi chạy vào ngày khác. Nạp lại seed trước các kịch bản ghi dữ liệu nếu muốn khôi phục trạng thái ban đầu; các kịch bản `GET`/thẩm định chỉ đọc không cần nạp lại.

Quy mô: 10.000–15.000 dòng cho 13 bảng; `RESOURCE` có 20.000 dòng để chia thành đủ 10.000 sách vật lý và 10.000 tạp chí số; `AUTHOR_OF` có 20.000 dòng để mỗi resource có một liên kết tác giả. `BOOK_COPY` có 12.000 dòng.

## Mượn sách

| Trường hợp | Bản ghi dùng | Kết quả mong đợi |
|---|---|---|
| Sinh viên đủ điều kiện, sách công khai | `M0000001`, `COPY00010001` | Mượn thành công; hạn trả 14 ngày |
| Giảng viên đủ điều kiện | `M0000010`, `COPY00010001` | Mượn thành công; hạn trả 30 ngày |
| Thành viên không tồn tại/không phải thành viên | mã member không tồn tại | Bị từ chối |
| Đạt hạn mức sinh viên (3 lượt đang mở) | `M0000002` | Bị từ chối do đủ hạn mức |
| Đạt hạn mức giảng viên (10 lượt đang mở) | `M0000005` | Bị từ chối do đủ hạn mức |
| Có sách quá hạn chưa trả | `M0000003` | Bị từ chối do quá hạn |
| Có phí phạt chưa trả | `M0000004` | Bị từ chối do còn phí chưa thanh toán |
| Bản sao đã được mượn | `COPY00000001` | Bị từ chối do bản sao không sẵn sàng |
| Sách private không khai báo license | `M0000001`, `COPY00010002` (tài nguyên 2) | Bị từ chối vì chưa cấu hình license |
| Đủ license duy nhất bắt buộc cho sách | `M0000011`, `COPY00010003` (tài nguyên 3) | Mượn thành công với license 1 |
| Thiếu một license trong hai license bắt buộc | `M0000011`, `COPY00010004` (tài nguyên 4) | Bị từ chối vì chỉ có license 1 |
| Có đủ license | `M0000010`, `COPY00010004` | Mượn thành công; người 10 có license 1 và 2 |
| Tác giả được miễn license cho tài nguyên của mình | `M0000013`, `COPY00010006` (tài nguyên 6) | Mượn thành công theo nhánh tác giả |

Gọi `POST /api/borrows` với body `{"memberId":"...","copyId":"..."}`. Các copy `COPY00010001` đến `COPY00010006` là bản sao còn trống cho tài nguyên cùng số ID.

## Trả sách và phí phạt

| Trường hợp | ID | Kết quả mong đợi |
|---|---:|---|
| Trả trễ, chưa có fine trước đó | borrow `21` | Tạo fine `Unpaid` mới 50.000 |
| Trả trễ khi đã có khoản phạt `Unpaid` | borrow `16` | Cộng thêm 50.000 vào fine `2` |
| Trả trễ khi khoản phạt cũ đã `Completed` | borrow `17` | Giữ lịch sử cũ và tạo fine `Unpaid` mới 50.000 |
| Trả đúng hạn ngay ngày đến hạn | borrow `18` | Không tạo phí mới |
| Trả lượt đã được trả | borrow `19` | Bị từ chối `already returned` |
| Ngày trả sớm hơn ngày mượn | borrow `20` | Bị từ chối `invalid date range` |
| ID lượt mượn không tồn tại | ví dụ `20000` | Bị từ chối `not found` |
| Thanh toán fine chưa trả | fine `1` | Thành công; thêm payment transaction, đổi sang `Completed` |
| Thanh toán fine đã hoàn tất | fine `3` | Bị từ chối thanh toán trùng; fine `3` có nhiều giao dịch để kiểm tra lịch sử |

Gọi `POST /api/borrows/{id}/return` với ngày trả phù hợp; để dùng ngày hiện tại, gửi body rỗng hoặc không truyền `returnDate`. Thanh toán qua `POST /api/fines/{id}/payments`.

## Truy cập tạp chí số và license

| Trường hợp | Tài nguyên / người dùng | Kết quả mong đợi |
|---|---|---|
| Guest đọc journal công khai | `10001`, không truyền `personId` | Cho phép và ghi log |
| Person tồn tại đọc journal công khai | `10001`, person `1` | Cho phép theo `is_public = TRUE`, kể cả khi không phải tác giả và không có license bắt buộc |
| Guest đọc journal private | `10002`, không truyền `personId` | Từ chối; không ghi log truy cập bị chặn |
| Tài khoản không có license đọc journal private không cấu hình license | `10002`, person `1` | Từ chối do journal private chưa khai báo license |
| Có đủ một license bắt buộc | `10003`, person `11` | Cho phép; person 11 có license 1 |
| Thiếu một trong hai license bắt buộc | `10004`, person `9` | Từ chối; person 9 chỉ có license 1 |
| Có đủ hai license bắt buộc | `10004`, person `10` | Cho phép; person 10 có license 1 và 2 |
| Tác giả đọc journal private | `10005`, person `8` | Cho phép theo nhánh tác giả, dù thiếu license 2 |
| Person ID không tồn tại | `10001`, person `20000` | Từ chối với lý do không tìm thấy PERSON |
| Resource không có subtype journal | `20000` | Endpoint journal trả not found; resource detail có loại `UNKNOWN` |
| Eligibility chỉ đọc | gọi `GET /api/resources/{id}/eligibility` | Không phát sinh thêm `ACCESS_LOG` |

Đọc trực tuyến qua `POST /api/digital-resources/{id}/read` hoặc endpoint tương thích `/api/digital-journals/{id}/access`. Tài nguyên `1` có cả `PHYSICAL_BOOK` và `DIGITAL_JOURNAL`, dùng để kiểm tra loại `BOTH` trong danh sách tài nguyên.

## License thủ công và tác giả

- Cấp trùng person `11`, license `1`: bị từ chối vì đã có quyền.
- Cấp person `15000`, license `10000`: thành công; có thể thu hồi lại để kiểm tra.
- Thu hồi grant `4`: xóa được quyền person `11` / license `1`; thu hồi lần nữa hoặc grant `20000` trả not found.
- Tác giả `1` liên kết với person `13`; tác giả `2` liên kết với person `8`; tác giả `3` chưa liên kết; tác giả `4` liên kết person `12001` không phải university member; tác giả `10001` cũng chưa liên kết.
- Gắn tác giả `10001` với person `14000`: thành công. Gắn tác giả khác với person `13` đã được liên kết: bị từ chối do unique. Tài nguyên `7` thuộc tác giả chưa liên kết.
- Các đầu vào sai định dạng (ID âm/0, member ID rỗng, thiếu trường bắt buộc) cần kiểm tra trực tiếp qua API; chúng không cần bản ghi đặc biệt trong seed. Có thể kiểm tra cạnh tranh bằng hai yêu cầu mượn đồng thời cùng copy còn trống `COPY00010001`. Seed hiện không có member chỉ còn đúng một suất; muốn kiểm tra riêng cạnh tranh theo hạn mức cần thêm fixture member có 2 lượt mượn đang mở (sinh viên) hoặc 9 lượt (giảng viên).

Các API thay đổi trạng thái nên được chạy riêng lẻ hoặc nạp lại seed trước mỗi lượt kiểm tra. Seed tạo dữ liệu cho ứng dụng; các procedure trong `SQL_Reference` là tài liệu tham khảo và không được tạo bởi tệp này.

