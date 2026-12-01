SELECT m.title, r.name AS room_name, s.start_time
FROM showtimes s
JOIN movies m ON m.id = s.movie_id
JOIN rooms r ON r.id = s.room_id
WHERE m.genre = 'ACTION'
  AND s.start_time >= '2026-12-04 00:00:00'
  AND s.start_time < '2026-12-07 00:00:00'
ORDER BY s.start_time ASC, r.name ASC;
