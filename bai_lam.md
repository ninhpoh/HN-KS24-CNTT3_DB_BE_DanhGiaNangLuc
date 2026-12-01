# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/movies/{id}/showtimes
- [x] F1  - [x] F2  - [x] F3  - [ ] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Tôi chọn **khoá bi quan (Pessimistic Write Lock – `SELECT ... FOR UPDATE`)** thông qua `@Lock(LockModeType.PESSIMISTIC_WRITE)` trên `ShowtimeRepository.findByIdForUpdate(id)` kết hợp ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`. Khi nhiều luồng cùng đặt vào một suất chiếu, các giao dịch được tuần tự hoá tại hàng suất chiếu đó, nên luồng sau luôn đọc đúng số ghế còn lại sau khi luồng trước đã commit hoặc rollback (thay vì đọc dữ liệu cũ rồi trừ âm, hay khiến request hợp lệ bị trả `409` oan trong lúc chờ một request khác thanh toán lỗi). Tôi đã kiểm chứng cách này bằng các test đa luồng (`CountDownLatch` + `ExecutorService` + `TestRestTemplate`) trong `BookingApiTest`: `datVeDongThoiKhongBanVuotSoGhe` (20 luồng tranh 7 ghế) và `datVeDongThoiLanRequestLoiThanhToanVanDungMaVaDuLieu` (10 luồng vừa hợp lệ vừa quá hạn mức 1.000.000đ tranh 6 ghế).

### Cách bạn hoàn tác khi thanh toán lỗi

Phương thức `BookingService.createBooking` được bọc trong `@Transactional`. Sau khi kiểm tra đủ ghế và trừ `availableSeats` trên entity `Showtime`, hệ thống gọi `paymentGateway.charge(customerId, totalAmount)` trước khi lưu `Booking`. Vì `PaymentFailedException` kế thừa `RuntimeException`, khi cổng thanh toán từ chối giao dịch (tổng tiền > 1.000.000đ), Spring tự động rollback toàn bộ transaction đang giữ khoá: `available_seats` của suất chiếu giữ nguyên như ban đầu và không có bản ghi `Booking` nào được chèn vào bảng `bookings`, sau đó `GlobalExceptionHandler` ánh xạ ngoại lệ thành phản hồi `402 PAYMENT_FAILED`.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Lớp test: `vn.rikkei.cinemabox.BookingApiTest` (`src/test/java/vn/rikkei/cinemabox/BookingApiTest.java`):

1. `datVeThanhCongChoKhachStandard`: Đặt vé thành công cho khách `STANDARD`, kiểm tra HTTP `201`, `totalAmount = price * quantity`, `status = CONFIRMED`, có `paymentRef`, và `available_seats` giảm đúng.
2. `datVeThanhCongChoKhachGoldGiam5PhanTramLamTronXuong`: Đặt vé cho khách `GOLD` với giá vé lẻ (`75001`), kiểm tra giảm 5% và làm tròn xuống tới đồng (`71250`).
3. `loiValidateTraVe400ValidationFailed`: Kiểm tra thiếu trường bắt buộc, `quantity = 0`, `quantity = 6`, và JSON sai định dạng đều trả `400 VALIDATION_FAILED`.
4. `khongTonTaiKhachHoacSuatChieuTraVe404NotFound`: Kiểm tra `customerId` hoặc `showtimeId` không tồn tại đều trả `404 NOT_FOUND`.
5. `khongDuGheTraVe409NotEnoughSeatsVaKhongThayDoiDuLieu`: Đặt vượt `available_seats` trả `409 NOT_ENOUGH_SEATS` và giữ nguyên `available_seats` cùng bảng `bookings`.
6. `thanhToanBiTuChoiHoanTacDuLieuTraVe402PaymentFailed`: Tổng tiền `1.250.000 > 1.000.000` khiến `FakePaymentGateway` từ chối, API trả `402 PAYMENT_FAILED`, chứng minh dữ liệu hoàn tác hoàn toàn (`available_seats` không đổi, không có vé nào được lưu).
7. `huyVeConfirmedThanhCongVaHuyLaiTraVe409InvalidState`: Kiểm tra `POST /api/bookings/{id}/cancel` trả `200`, `status = CANCELLED`, hoàn lại ghế; huỷ lần 2 trả `409 INVALID_STATE`; vé không tồn tại trả `404 NOT_FOUND`.
8. `rangBuocDatabaseKhongChoPhepAvailableSeatsAm`: Chạy câu `UPDATE showtimes SET available_seats = -1` trực tiếp qua `JdbcTemplate`, xác nhận DB ném `DataIntegrityViolationException` nhờ ràng buộc `CHECK (available_seats >= 0)`.
9. `datVeDongThoiKhongBanVuotSoGhe`: 20 luồng đồng thời đặt vào suất có 7 ghế (`quantity = 2`); xác nhận đúng 3 luồng `201`, 17 luồng `409 NOT_ENOUGH_SEATS`, `available_seats = 1`, `1 + 6 = 7`, mọi vé `CONFIRMED` đều có `payment_ref`.
10. `datVeDongThoiLanRequestLoiThanhToanVanDungMaVaDuLieu`: 5 luồng lỗi thanh toán (`quantity = 5`, tổng `1.250.000`) chạy song song với 5 luồng hợp lệ (`quantity = 2`, suất 6 ghế); xác nhận cả 3 suất hợp lệ đều đặt thành công (`201`, không bị `409` oan), `available_seats` về `0`, luồng lỗi nhận `402`/`409` đúng quy tắc.
11. `huyVeDongThoiChiHoanGheMotLan`: 10 luồng cùng huỷ 1 vé `CONFIRMED`; xác nhận chỉ 1 luồng `200`, 9 luồng `409 INVALID_STATE`, ghế chỉ cộng lại đúng 1 lần.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Lập kế hoạch xử lý toàn bộ API đặt vé, đồng thời, hoàn tác và test nâng cao trước khi viết code. | Tạo `ke-hoach.md` ghi rõ cấu trúc DTO, exception, `PESSIMISTIC_WRITE` trên `Showtime`/`Booking`, `CHECK (available_seats >= 0)` trong `schema.sql`, và các ca test JUnit 5. | **Giữ** toàn bộ cấu trúc kế hoạch; kiểm tra lại `FakePaymentGateway` (delay 80ms) và `LOCK_TIMEOUT=10000` trong `application.properties` để chắc chắn luồng chờ khoá không bị timeout. |
| 2 | Cách tính giảm giá 5% cho khách `GOLD` làm tròn xuống tới đồng và tránh bán lố khi có request lỗi thanh toán chạy song song. | Dùng `(rawAmount * 95) / 100` (hoặc `BigDecimal` với `RoundingMode.FLOOR`); giữ `SELECT ... FOR UPDATE` trong suốt `paymentGateway.charge(...)` thay vì trừ ghế trước rồi hoàn bằng giao dịch riêng. | **Giữ & sửa**: chọn `BigDecimal` (`RoundingMode.FLOOR`) để tránh nguy cơ tràn `long` khi nhân, và **kiểm chứng** giả thuyết chống `409` oan bằng test `datVeDongThoiLanRequestLoiThanhToanVanDungMaVaDuLieu` (cả 3/3 request hợp lệ đều đặt được đủ 6 ghế dù chạy song song với 5 request lỗi `402`). |
| 3 | Cách đảm bảo API huỷ vé `POST /api/bookings/{id}/cancel` an toàn khi gọi đồng thời và định dạng `createdAt` giống ví dụ `2026-12-01T09:02:11`. | Khoá cả `Booking` (`findByIdForUpdate`) trước khi khoá `Showtime`, thêm `@JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")` vào `BookingResponse.createdAt`. | **Giữ**: kiểm chứng bằng `huyVeDongThoiChiHoanGheMotLan` (10 luồng huỷ cùng lúc chỉ 1 luồng thành công `200`, 9 luồng nhận `409 INVALID_STATE`, ghế không bị cộng dồn). |
