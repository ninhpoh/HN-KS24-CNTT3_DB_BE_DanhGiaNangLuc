-- F3. Phòng có nhiều suất chiếu (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;

SELECT ROOMS.NAME AS room_name, COUNT(SHOWTIMES.id) AS so_suat, SUM(SHOWTIMES.available_seats) AS tong_ghe_trong
FROM ROOMS
         JOIN SHOWTIMES ON ROOMS.id = SHOWTIMES.room_id
GROUP BY ROOMS.NAME
HAVING COUNT(SHOWTIMES.id) >= 3
ORDER BY so_suat DESC,
         room_name ASC;
