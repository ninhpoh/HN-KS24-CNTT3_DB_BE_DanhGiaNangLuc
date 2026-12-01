-- I3. Vé đã xác nhận của các suất ngày 05/12/2026 (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;

SELECT BOOKINGS.id AS booking_id, CUSTOMERS.full_name, SHOWTIMES.start_time
FROM BOOKINGS
         JOIN CUSTOMERS ON BOOKINGS.customer_id = CUSTOMERS.id
         JOIN SHOWTIMES ON BOOKINGS.showtime_id = SHOWTIMES.id
WHERE BOOKINGS.status = 'CONFIRMED'
  AND SHOWTIMES.start_time >= '2026-12-05 00:00:00'
  AND SHOWTIMES.start_time <  '2026-12-06 00:00:00'
ORDER BY SHOWTIMES.start_time ASC,
         BOOKINGS.ID ASC;