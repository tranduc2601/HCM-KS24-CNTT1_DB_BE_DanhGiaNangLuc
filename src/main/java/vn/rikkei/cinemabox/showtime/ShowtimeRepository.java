package vn.rikkei.cinemabox.showtime;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ShowtimeRepository extends JpaRepository<Showtime, Long> {

    @Query("SELECT s FROM Showtime s JOIN FETCH s.room WHERE s.movie.id = :movieId ORDER BY s.startTime ASC")
    List<Showtime> findByMovieIdOrderByStartTimeAsc(@Param("movieId") Long movieId);
}
