SELECT m.title, m.age_rating, m.duration_min
FROM movies m
WHERE m.age_rating IN ('T16', 'T18')
ORDER BY m.age_rating DESC, m.title ASC;
