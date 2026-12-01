-- I2. Suất chiếu phim hành động từ 04/12 đến 06/12 (xem đề). Viết MỘT câu SELECT bên dưới, kết thúc bằng dấu ;

SELECT title, ROOMS.NAME, SHOWTIMES.START_TIME
FROM movies
         JOIN showtimes ON movies.id = showtimes.movie_id
         JOIN rooms ON showtimes.room_id = rooms.id
WHERE genre = 'ACTION'
  AND SHOWTIMES.start_time >= '2026-12-04 00:00:00'
  AND SHOWTIMES.start_time <  '2026-12-07 00:00:00'
ORDER BY title ASC,
         rooms.name ASC;