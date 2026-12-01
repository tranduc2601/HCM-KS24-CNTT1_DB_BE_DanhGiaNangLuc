SELECT r.name AS room_name,
       COUNT(s.id) AS so_suat,
       SUM(s.available_seats) AS tong_ghe_trong
FROM rooms r
JOIN showtimes s ON s.room_id = r.id
GROUP BY r.id, r.name
HAVING COUNT(s.id) >= 3
ORDER BY so_suat DESC, r.name ASC;
