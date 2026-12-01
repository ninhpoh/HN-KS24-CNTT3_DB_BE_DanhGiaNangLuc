-- F2. Doanh thu theo ngày chiếu (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;

SELECT
    (SHOWTIMES.start_time) AS ngay,
    COUNT(BOOKINGS.id) AS so_luot_dat,
    SUM(BOOKINGS.total_amount) AS doanh_thu
FROM BOOKINGS
         JOIN SHOWTIMES ON BOOKINGS.showtime_id = SHOWTIMES.id
WHERE BOOKINGS.status = 'CONFIRMED'
GROUP BY  (SHOWTIMES.start_time)
ORDER BY ngay ASC;