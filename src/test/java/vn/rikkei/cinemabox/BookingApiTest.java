package vn.rikkei.cinemabox;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<Long> createdShowtimeIds = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (Long sid : createdShowtimeIds) {
            jdbcTemplate.update("DELETE FROM bookings WHERE showtime_id = ?", sid);
            jdbcTemplate.update("DELETE FROM showtimes WHERE id = ?", sid);
        }
        createdShowtimeIds.clear();
    }

    private Showtime createShowtime(long price, int availableSeats) {
        Showtime s = new Showtime();
        s.setMovie(movieRepository.findById(1L).orElseThrow());
        s.setRoom(roomRepository.findById(1L).orElseThrow());
        s.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 0));
        s.setPrice(price);
        s.setAvailableSeats(availableSeats);
        Showtime saved = showtimeRepository.save(s);
        createdShowtimeIds.add(saved.getId());
        return saved;
    }

    @Test
    void createBooking_standardAndGoldDiscount() throws Exception {
        Showtime st = createShowtime(105_000L, 10);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(210_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").isNotEmpty());

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":1,\"showtimeId\":" + st.getId() + ",\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(99_750))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));

        assertEquals(7, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    void createBooking_validationNotFoundAndNotEnoughSeats() throws Exception {
        Showtime st = createShowtime(80_000L, 2);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":6}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":9999,\"showtimeId\":" + st.getId() + ",\"quantity\":1}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":3}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NOT_ENOUGH_SEATS"));

        assertEquals(2, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    void createBooking_paymentFailed_rollsBackSeatsAndBookings() throws Exception {
        Showtime st = createShowtime(600_000L, 5);

        mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":2}"))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.status").value(402))
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));

        assertEquals(5, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());
        Integer confirmed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class, st.getId());
        assertEquals(0, confirmed);
    }

    @Test
    void cancelBooking_restoresSeatsAndRejectsSecondCancel() throws Exception {
        Showtime st = createShowtime(100_000L, 5);

        MvcResult res = mvc.perform(post("/api/bookings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":3}"))
                .andExpect(status().isCreated())
                .andReturn();
        String body = res.getResponse().getContentAsString();
        long bookingId = Long.parseLong(body.replaceAll(".*\"id\":(\\d+).*", "$1"));
        assertEquals(2, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(bookingId))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(5, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());

        mvc.perform(post("/api/bookings/" + bookingId + "/cancel"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_STATE"));
        assertEquals(5, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());

        mvc.perform(post("/api/bookings/999999/cancel"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void databaseConstraint_blocksNegativeAvailableSeats() {
        Showtime st = createShowtime(80_000L, 1);
        assertThrows(DataIntegrityViolationException.class, () ->
                jdbcTemplate.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", st.getId()));
    }

    @Test
    void concurrentBookings_singleShowtime_noOversellNoFalseReject() throws Exception {
        Showtime st = createShowtime(50_000L, 10);
        int threads = 12;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit((Callable<Integer>) () -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":1}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        ready.await();
        start.countDown();

        int ok = 0;
        int conflict = 0;
        for (Future<Integer> f : futures) {
            int code = f.get();
            if (code == 201) ok++;
            else if (code == 409) conflict++;
            else throw new AssertionError("Unexpected status: " + code);
        }
        pool.shutdown();

        assertEquals(10, ok);
        assertEquals(2, conflict);
        assertEquals(0, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());
        Integer confirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND payment_ref IS NOT NULL",
                Integer.class, st.getId());
        assertEquals(10, confirmedSeats);
    }

    @Test
    void concurrentBookings_twoShowtimes_bothExact() throws Exception {
        Showtime stA = createShowtime(70_000L, 6);
        Showtime stB = createShowtime(80_000L, 6);
        int perShowtime = 8;
        int totalThreads = perShowtime * 2;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futuresA = new ArrayList<>();
        List<Future<Integer>> futuresB = new ArrayList<>();

        for (int i = 0; i < perShowtime; i++) {
            futuresA.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + stA.getId() + ",\"quantity\":1}"))
                        .andReturn().getResponse().getStatus();
            }));
            futuresB.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + stB.getId() + ",\"quantity\":1}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        ready.await();
        start.countDown();

        int okA = 0, conflictA = 0, okB = 0, conflictB = 0;
        for (Future<Integer> f : futuresA) {
            int code = f.get();
            if (code == 201) okA++;
            else if (code == 409) conflictA++;
            else throw new AssertionError("Unexpected status A: " + code);
        }
        for (Future<Integer> f : futuresB) {
            int code = f.get();
            if (code == 201) okB++;
            else if (code == 409) conflictB++;
            else throw new AssertionError("Unexpected status B: " + code);
        }
        pool.shutdown();

        assertEquals(6, okA);
        assertEquals(2, conflictA);
        assertEquals(6, okB);
        assertEquals(2, conflictB);
        assertEquals(0, showtimeRepository.findById(stA.getId()).orElseThrow().getAvailableSeats());
        assertEquals(0, showtimeRepository.findById(stB.getId()).orElseThrow().getAvailableSeats());
    }

    @Test
    void concurrentBookings_mixedWithPaymentFailures_exactStatusesAndSeats() throws Exception {
        Showtime st = createShowtime(250_000L, 11);
        int totalThreads = 7;
        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();

        for (int i = 0; i < 4; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":5}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        for (int i = 0; i < 3; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return mvc.perform(post("/api/bookings")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"customerId\":2,\"showtimeId\":" + st.getId() + ",\"quantity\":2}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        ready.await();
        start.countDown();

        int created = 0;
        int paymentFailed = 0;
        for (Future<Integer> f : futures) {
            int code = f.get();
            if (code == 201) created++;
            else if (code == 402) paymentFailed++;
            else throw new AssertionError("Unexpected status: " + code);
        }
        pool.shutdown();

        assertEquals(3, created);
        assertEquals(4, paymentFailed);
        assertEquals(5, showtimeRepository.findById(st.getId()).orElseThrow().getAvailableSeats());
        Integer confirmedSeats = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED' AND payment_ref IS NOT NULL",
                Integer.class, st.getId());
        assertEquals(6, confirmedSeats);
    }
}
