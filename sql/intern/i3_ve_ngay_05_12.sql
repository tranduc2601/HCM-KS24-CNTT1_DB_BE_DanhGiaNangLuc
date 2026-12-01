SELECT b.id AS booking_id, c.full_name, m.title, s.start_time, b.quantity
FROM bookings b
JOIN customers c ON c.id = b.customer_id
JOIN showtimes s ON s.id = b.showtime_id
JOIN movies m ON m.id = s.movie_id
WHERE b.status = 'CONFIRMED'
  AND s.start_time >= '2026-12-05 00:00:00'
  AND s.start_time < '2026-12-06 00:00:00'
ORDER BY s.start_time ASC, b.id ASC;
