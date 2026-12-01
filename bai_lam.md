# Bài làm CinemaBox – Database + Backend

Họ tên: Trần Minh Đức
Mã sinh viên: PTIT-HCM-085
Lớp: HCM-K24-CNTT1

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [x] I1  - [x] I2  - [x] I3  - [x] Endpoint GET /api/movies/{id}/showtimes
- [x] F1  - [x] F2  - [x] F3  - [x] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):
1. Hoàn thành 6 tệp SQL (`i1`, `i2`, `i3`, `f1_refunds`, `f2`, `f3`), đã kiểm tra trên H2 chế độ MySQL.
2. Hoàn thành `GET /api/movies/{id}/showtimes`, 3 endpoint khách hàng (`/api/customers`), xử lý lỗi trong `GlobalExceptionHandler` và 9 test trong `Phase1ApiTest` (chạy xanh cùng 2 test của `TuKiemTraTest`).

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

`BookingService` khóa theo từng `showtimeId` bằng `ReentrantLock` ở ngoài `TransactionTemplate`, bên trong vẫn giữ `PESSIMISTIC_WRITE` (`SELECT ... FOR UPDATE`) và ràng buộc `CHECK (available_seats >= 0)` trong `schema.sql`. Nhờ tách khóa theo `showtimeId`, các suất khác nhau chạy song song, còn các luồng cùng một suất xếp hàng ngoài transaction nên không giữ kết nối Hikari trong lúc `FakePaymentGateway` ngủ 80 ms. Đã kiểm chứng qua 3 test đồng thời trong `BookingApiTest` (12 luồng vào 1 suất, 16 luồng vào 2 suất, 7 luồng trộn lỗi thanh toán).

### Cách bạn hoàn tác khi thanh toán lỗi

`BookingService.createInternal` chạy trong `TransactionTemplate.execute(...)` và gọi `paymentGateway.charge(...)` trước khi sửa `available_seats` hay chèn `Booking`. Khi `PaymentFailedException` xảy ra, transaction tự rollback, `GlobalExceptionHandler` trả 402 `PAYMENT_FAILED`, và `finally` mới mở khóa `showtimeId`. Các luồng sau luôn thấy số ghế chưa bị trừ và không có vé `CONFIRMED` nào sót lại.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Tổng 17 test tự viết (`Phase1ApiTest`: 9, `BookingApiTest`: 8) chạy xanh cùng 2 test của `TuKiemTraTest`:

1. `Phase1ApiTest`: kiểm tra `GET /api/movies/{id}/showtimes` (sắp xếp `startTime`, trả `[]` khi chưa có suất, 404 khi thiếu phim) và API khách hàng (tạo mới mặc định `STANDARD`, validation 400 có `details`, trùng email 409, JSON lỗi 400, chi tiết, phân trang, lọc `memberLevel`, lỗi tham số).
2. `BookingApiTest.createBooking_standardAndGoldDiscount`: tính tiền thường và giảm 5% làm tròn xuống cho `GOLD`, sinh `paymentRef`, trừ ghế.
3. `BookingApiTest.createBooking_validationNotFoundAndNotEnoughSeats`: `quantity = 6` trả 400 `VALIDATION_FAILED`, thiếu khách trả 404, thiếu ghế trả 409 `NOT_ENOUGH_SEATS` và giữ nguyên ghế.
4. `BookingApiTest.createBooking_paymentFailed_rollsBackSeatsAndBookings`: đơn 1.200.000 đồng trả 402 `PAYMENT_FAILED`, ghế giữ nguyên, số vé `CONFIRMED` bằng 0.
5. `BookingApiTest.cancelBooking_restoresSeatsAndRejectsSecondCancel`: `POST /api/bookings/{id}/cancel` trả lại ghế và đổi thành `CANCELLED`, huỷ lần hai trả 409 `INVALID_STATE`, id lạ trả 404.
6. `BookingApiTest.databaseConstraint_blocksNegativeAvailableSeats`: cập nhật trực tiếp `available_seats = -1` bị H2 chặn bằng `DataIntegrityViolationException`.
7. `BookingApiTest.concurrentBookings_singleShowtime_noOversellNoFalseReject`: 12 luồng đặt cùng 1 suất 10 ghế, đúng 10 request 201, 2 request 409, `available_seats` còn 0.
8. `BookingApiTest.concurrentBookings_twoShowtimes_bothExact`: 16 luồng đặt song song 2 suất (mỗi suất 6 ghế), cả hai suất bán đúng 6 ghế.
9. `BookingApiTest.concurrentBookings_mixedWithPaymentFailures_exactStatusesAndSeats`: 7 luồng vào cùng 1 suất 11 ghế (4 luồng 5 vé lỗi 402, 3 luồng 2 vé hợp lệ), đúng 4 request 402, 3 request 201 và còn 5 ghế.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | `POST /api/bookings` chạy trên H2 `MODE=MySQL` (Hikari pool 10 kết nối, `LOCK_TIMEOUT=10000`) với `FakePaymentGateway.charge` ngủ 80 ms. So sánh 3 hướng (optimistic retry, trừ ghế trước rồi hoàn nếu lỗi, khóa bi quan) theo 4 tiêu chí: không âm ghế, không cạn pool khi 50 luồng đồng thời, không trả 409 nhầm cho request hợp lệ khi một request khác đang chờ `charge` rồi lỗi, và hai `showtimeId` khác nhau vẫn chạy song song. | AI trả lời dài kèm code cho cả 3 hướng: (1) thêm cột `@Version` để retry tối đa 3 lần khi `OptimisticLockException`; (2) trừ ghế trước ở TX1, gọi `charge` ngoài TX rồi hoàn ghế ở TX2 nếu lỗi; (3) dùng `ConcurrentHashMap<Long, ReentrantLock>` bọc ngoài transaction, bên trong vẫn khóa `PESSIMISTIC_WRITE`, kèm class `ShowtimeLockManager` riêng và scheduled cleanup dọn map. | Bỏ hướng (1) vì đụng độ cao làm retry nhiều lần, mất kiểm soát thứ tự. Bỏ hướng (2) vì trong 80 ms chờ thanh toán lỗi, ghế bị tạm giữ khiến luồng hợp lệ đến cùng lúc bị trả 409 sai quy tắc 4.3.2. Bỏ luôn class `ShowtimeLockManager` và job dọn map vì thừa với quy mô bài, giữ `ConcurrentHashMap` + `ReentrantLock` ngay trong `BookingService` và sửa thứ tự gọi `charge` trước khi ghi DB để lỗi 402 không tốn lượt ghi. Kiểm chứng bằng `concurrentBookings_mixedWithPaymentFailures_exactStatusesAndSeats`. |
| 2 | Nếu đặt `ReentrantLock` ở hàm public của `BookingService` rồi gọi `this.createInternal()` gắn `@Transactional`, Spring AOP proxy có mở transaction và chờ commit xong mới mở khóa không? Viết lại sao cho rollback xong mới nhả khóa và không gặp `LazyInitializationException` khi `open-in-view=false`. | AI giải thích cơ chế Spring AOP self-invocation bỏ qua proxy, rồi gợi ý tạo thêm bean `BookingTransactionExecutor` tách riêng chứa hàm `@Transactional(propagation = REQUIRES_NEW)` và tạo thêm interface `BookingMapper`, hoặc dùng `TransactionTemplate`. | Bỏ `BookingTransactionExecutor` và `BookingMapper` vì đẻ thêm file không cần thiết cho nghiệp vụ nhỏ, chỉ giữ `TransactionTemplate` trực tiếp trong `BookingService` và gọi `BookingResponse.from(booking)` ngay trong `createInternal`/`cancelInternal`. Kiểm chứng rollback bằng `createBooking_paymentFailed_rollsBackSeatsAndBookings`. |
| 3 | Với `POST /api/bookings/{id}/cancel` và `CHECK (available_seats >= 0)` trong `schema.sql`: làm sao chặn race condition khi 2 request cùng huỷ 1 vé hoặc 1 huỷ 1 đặt trên cùng suất chiếu, đồng thời tách mã lỗi để `DataIntegrityViolationException` không che mất mã lỗi nghiệp vụ? | AI gợi ý bọc `synchronized` lên toàn hàm `cancel`, hoặc tìm `showtimeId` trước rồi dùng chung `showtimeLocks` theo `showtimeId`, khóa `Booking` rồi `Showtime` bằng `PESSIMISTIC_WRITE`, thêm enum `BookingStatus`, 3 exception riêng trong `GlobalExceptionHandler` và trigger/check constraint trong `schema.sql`. | Bỏ `synchronized` toàn hàm vì làm nghẽn cả các suất khác nhau; bỏ enum `BookingStatus` vì DB và entity mẫu `Booking` đang dùng `String`. Giữ cách lấy `showtimeId` để dùng chung `showtimeLocks`, khóa `PESSIMISTIC_WRITE`, giữ 3 exception (`NotEnoughSeatsException`, `InvalidStateException`, `PaymentFailedException`) và `CHECK (available_seats >= 0)` trong `schema.sql`. Kiểm chứng bằng `cancelBooking_restoresSeatsAndRejectsSecondCancel` và `databaseConstraint_blocksNegativeAvailableSeats`. |
| 4 | Khi viết test đồng thời JUnit 5 trên `MockMvc` với `ExecutorService` và `CountDownLatch` trộn 4 luồng 5 vé (1.250.000 đồng, lỗi 402) với 3 luồng 2 vé (500.000 đồng, 201) trên suất 6 ghế, vì sao test có thể fail 409? Sửa thiết kế test sao cho không phụ thuộc thứ tự OS lập lịch luồng. | AI gợi ý 2 cách: (1) dùng `CyclicBarrier` hoặc `Thread.sleep(50)` để ép nhóm 5 vé chạy trước nhóm 2 vé; hoặc (2) tách test giữ nguyên 6 ghế nhưng chấp nhận `status == 402 \|\| status == 409` cho nhóm 5 vé; hoặc tăng ghế khởi tạo của suất test lên 11 để 3 luồng 2 vé lấy 6 ghế xong vẫn còn 5 ghế. | Bỏ `Thread.sleep(50)` và `402 \|\| 409` vì vừa chậm vừa làm lỏng assertion, che mất lỗi nếu code thực sự trả 409 nhầm. Chọn cách đặt 11 ghế để kiểm chứng dứt khoát đúng 4 request 402 và 3 request 201 bất kể thứ tự OS lập lịch, thêm `concurrentBookings_twoShowtimes_bothExact` cho 2 suất song song. Chạy `./gradlew.bat clean test` xanh 19/19 test. |
