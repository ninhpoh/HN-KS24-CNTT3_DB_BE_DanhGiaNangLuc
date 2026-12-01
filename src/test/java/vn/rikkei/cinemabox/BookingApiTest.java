package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import vn.rikkei.cinemabox.booking.Booking;
import vn.rikkei.cinemabox.booking.BookingRepository;
import vn.rikkei.cinemabox.booking.BookingResponse;
import vn.rikkei.cinemabox.common.ApiError;
import vn.rikkei.cinemabox.movie.MovieRepository;
import vn.rikkei.cinemabox.showtime.RoomRepository;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BookingApiTest {

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private ShowtimeRepository showtimeRepository;

    @Autowired
    private BookingRepository bookingRepository;

    @Autowired
    private MovieRepository movieRepository;

    @Autowired
    private RoomRepository roomRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Showtime createTestShowtime(long price, int availableSeats) {
        Showtime showtime = new Showtime();
        showtime.setMovie(movieRepository.findById(1L).orElseThrow());
        showtime.setRoom(roomRepository.findById(1L).orElseThrow());
        showtime.setStartTime(LocalDateTime.of(2026, 12, 10, 19, 30));
        showtime.setPrice(price);
        showtime.setAvailableSeats(availableSeats);
        return showtimeRepository.saveAndFlush(showtime);
    }

    private int countConfirmedSeatsForShowtime(Long showtimeId) {
        Integer sum = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'",
                Integer.class,
                showtimeId);
        return sum != null ? sum : 0;
    }

    private int countBookingsForShowtime(Long showtimeId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM bookings WHERE showtime_id = ?",
                Integer.class,
                showtimeId);
        return count != null ? count : 0;
    }

    @Test
    void datVeThanhCongChoKhachStandard() {
        Showtime showtime = createTestShowtime(80_000L, 10);

        Map<String, Object> body = Map.of(
                "customerId", 2L,
                "showtimeId", showtime.getId(),
                "quantity", 2);
        ResponseEntity<BookingResponse> res = restTemplate.postForEntity("/api/bookings", body, BookingResponse.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        BookingResponse booking = res.getBody();
        assertThat(booking).isNotNull();
        assertThat(booking.id()).isNotNull();
        assertThat(booking.customerId()).isEqualTo(2L);
        assertThat(booking.showtimeId()).isEqualTo(showtime.getId());
        assertThat(booking.quantity()).isEqualTo(2);
        assertThat(booking.totalAmount()).isEqualTo(160_000L);
        assertThat(booking.status()).isEqualTo("CONFIRMED");
        assertThat(booking.paymentRef()).startsWith("PAY-");
        assertThat(booking.createdAt()).isNotNull();

        Showtime updated = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(updated.getAvailableSeats()).isEqualTo(8);
    }

    @Test
    void datVeThanhCongChoKhachGoldGiam5PhanTramLamTronXuong() {
        // price = 75_001 -> 95% = 71_250.95 -> làm tròn xuống 71_250
        Showtime showtime = createTestShowtime(75_001L, 10);

        Map<String, Object> body = Map.of(
                "customerId", 1L, // GOLD
                "showtimeId", showtime.getId(),
                "quantity", 1);
        ResponseEntity<BookingResponse> res = restTemplate.postForEntity("/api/bookings", body, BookingResponse.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CREATED);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().totalAmount()).isEqualTo(71_250L);
        assertThat(res.getBody().status()).isEqualTo("CONFIRMED");
    }

    @Test
    void loiValidateTraVe400ValidationFailed() {
        ResponseEntity<ApiError> missingFields = restTemplate.postForEntity(
                "/api/bookings", Map.of("customerId", 2L), ApiError.class);
        assertThat(missingFields.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(missingFields.getBody()).isNotNull();
        assertThat(missingFields.getBody().error()).isEqualTo("VALIDATION_FAILED");
        assertThat(missingFields.getBody().details()).isNotEmpty();

        ResponseEntity<ApiError> qtyZero = restTemplate.postForEntity(
                "/api/bookings", Map.of("customerId", 2L, "showtimeId", 1L, "quantity", 0), ApiError.class);
        assertThat(qtyZero.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(qtyZero.getBody().error()).isEqualTo("VALIDATION_FAILED");

        ResponseEntity<ApiError> qtySix = restTemplate.postForEntity(
                "/api/bookings", Map.of("customerId", 2L, "showtimeId", 1L, "quantity", 6), ApiError.class);
        assertThat(qtySix.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(qtySix.getBody().error()).isEqualTo("VALIDATION_FAILED");

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        ResponseEntity<ApiError> malformedJson = restTemplate.postForEntity(
                "/api/bookings", new HttpEntity<>("{bad-json", headers), ApiError.class);
        assertThat(malformedJson.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(malformedJson.getBody().error()).isEqualTo("VALIDATION_FAILED");
    }

    @Test
    void khongTonTaiKhachHoacSuatChieuTraVe404NotFound() {
        ResponseEntity<ApiError> missingCustomer = restTemplate.postForEntity(
                "/api/bookings", Map.of("customerId", 999_999L, "showtimeId", 1L, "quantity", 1), ApiError.class);
        assertThat(missingCustomer.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missingCustomer.getBody().error()).isEqualTo("NOT_FOUND");

        ResponseEntity<ApiError> missingShowtime = restTemplate.postForEntity(
                "/api/bookings", Map.of("customerId", 2L, "showtimeId", 999_999L, "quantity", 1), ApiError.class);
        assertThat(missingShowtime.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(missingShowtime.getBody().error()).isEqualTo("NOT_FOUND");
    }

    @Test
    void khongDuGheTraVe409NotEnoughSeatsVaKhongThayDoiDuLieu() {
        Showtime showtime = createTestShowtime(80_000L, 2);

        ResponseEntity<ApiError> res = restTemplate.postForEntity(
                "/api/bookings",
                Map.of("customerId", 2L, "showtimeId", showtime.getId(), "quantity", 3),
                ApiError.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().error()).isEqualTo("NOT_ENOUGH_SEATS");
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats()).isEqualTo(2);
        assertThat(countBookingsForShowtime(showtime.getId())).isZero();
    }

    @Test
    void thanhToanBiTuChoiHoanTacDuLieuTraVe402PaymentFailed() {
        // 5 * 250_000 = 1_250_000 > 1_000_000 -> FakePaymentGateway ném PaymentFailedException
        Showtime showtime = createTestShowtime(250_000L, 10);

        ResponseEntity<ApiError> res = restTemplate.postForEntity(
                "/api/bookings",
                Map.of("customerId", 2L, "showtimeId", showtime.getId(), "quantity", 5),
                ApiError.class);

        assertThat(res.getStatusCode()).isEqualTo(HttpStatus.PAYMENT_REQUIRED);
        assertThat(res.getBody()).isNotNull();
        assertThat(res.getBody().status()).isEqualTo(402);
        assertThat(res.getBody().error()).isEqualTo("PAYMENT_FAILED");

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        assertThat(after.getAvailableSeats()).isEqualTo(10);
        assertThat(countBookingsForShowtime(showtime.getId())).isZero();
    }

    @Test
    void huyVeConfirmedThanhCongVaHuyLaiTraVe409InvalidState() {
        Showtime showtime = createTestShowtime(90_000L, 10);

        BookingResponse created = restTemplate.postForEntity(
                "/api/bookings",
                Map.of("customerId", 2L, "showtimeId", showtime.getId(), "quantity", 3),
                BookingResponse.class).getBody();
        assertThat(created).isNotNull();
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats()).isEqualTo(7);

        ResponseEntity<BookingResponse> cancelledRes = restTemplate.postForEntity(
                "/api/bookings/" + created.id() + "/cancel", null, BookingResponse.class);
        assertThat(cancelledRes.getStatusCode()).isEqualTo(HttpStatus.OK);
        BookingResponse cancelled = cancelledRes.getBody();
        assertThat(cancelled).isNotNull();
        assertThat(cancelled.id()).isEqualTo(created.id());
        assertThat(cancelled.customerId()).isEqualTo(2L);
        assertThat(cancelled.showtimeId()).isEqualTo(showtime.getId());
        assertThat(cancelled.quantity()).isEqualTo(3);
        assertThat(cancelled.totalAmount()).isEqualTo(270_000L);
        assertThat(cancelled.status()).isEqualTo("CANCELLED");
        assertThat(cancelled.paymentRef()).isEqualTo(created.paymentRef());
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats()).isEqualTo(10);

        ResponseEntity<ApiError> secondCancel = restTemplate.postForEntity(
                "/api/bookings/" + created.id() + "/cancel", null, ApiError.class);
        assertThat(secondCancel.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(secondCancel.getBody().error()).isEqualTo("INVALID_STATE");
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats()).isEqualTo(10);

        ResponseEntity<ApiError> notFoundCancel = restTemplate.postForEntity(
                "/api/bookings/999999/cancel", null, ApiError.class);
        assertThat(notFoundCancel.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(notFoundCancel.getBody().error()).isEqualTo("NOT_FOUND");
    }

    @Test
    void rangBuocDatabaseKhongChoPhepAvailableSeatsAm() {
        Showtime showtime = createTestShowtime(80_000L, 5);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "UPDATE showtimes SET available_seats = -1 WHERE id = ?", showtime.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats()).isEqualTo(5);
    }

    @Test
    void datVeDongThoiKhongBanVuotSoGhe() throws Exception {
        int initialSeats = 7;
        Showtime showtime = createTestShowtime(80_000L, initialSeats);

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            long customerId = (i % 2 == 0) ? 2L : 4L;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return restTemplate.postForEntity(
                        "/api/bookings",
                        Map.of("customerId", customerId, "showtimeId", showtime.getId(), "quantity", 2),
                        String.class);
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        int created = 0;
        int notEnoughSeats = 0;
        for (Future<ResponseEntity<String>> f : futures) {
            ResponseEntity<String> res = f.get(15, TimeUnit.SECONDS);
            if (res.getStatusCode() == HttpStatus.CREATED) {
                created++;
            } else if (res.getStatusCode() == HttpStatus.CONFLICT) {
                assertThat(res.getBody()).contains("NOT_ENOUGH_SEATS");
                notEnoughSeats++;
            } else {
                throw new AssertionError("Unexpected status: " + res.getStatusCode() + " body=" + res.getBody());
            }
        }
        pool.shutdown();

        assertThat(created).isEqualTo(3);
        assertThat(notEnoughSeats).isEqualTo(17);

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        int soldSeats = countConfirmedSeatsForShowtime(showtime.getId());
        assertThat(after.getAvailableSeats()).isEqualTo(1);
        assertThat(after.getAvailableSeats() + soldSeats).isEqualTo(initialSeats);

        List<Booking> savedBookings = bookingRepository.findAll().stream()
                .filter(b -> b.getShowtime().getId().equals(showtime.getId()))
                .toList();
        assertThat(savedBookings).hasSize(3);
        assertThat(savedBookings).allSatisfy(b -> {
            assertThat(b.getStatus()).isEqualTo("CONFIRMED");
            assertThat(b.getPaymentRef()).isNotBlank();
        });
    }

    @Test
    void datVeDongThoiLanRequestLoiThanhToanVanDungMaVaDuLieu() throws Exception {
        int initialSeats = 6;
        // Giá 250_000: quantity=5 -> 1_250_000 (402 PAYMENT_FAILED), quantity=2 -> 500_000 (thành công)
        Showtime showtime = createTestShowtime(250_000L, initialSeats);

        int validThreads = 5;
        int failingThreads = 5;
        int totalThreads = validThreads + failingThreads;

        ExecutorService pool = Executors.newFixedThreadPool(totalThreads);
        CountDownLatch ready = new CountDownLatch(totalThreads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < failingThreads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return restTemplate.postForEntity(
                        "/api/bookings",
                        Map.of("customerId", 2L, "showtimeId", showtime.getId(), "quantity", 5),
                        String.class);
            }));
        }
        for (int i = 0; i < validThreads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return restTemplate.postForEntity(
                        "/api/bookings",
                        Map.of("customerId", 4L, "showtimeId", showtime.getId(), "quantity", 2),
                        String.class);
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        int validCreated = 0;
        int validNotEnough = 0;
        int failingPayment = 0;
        int failingNotEnough = 0;

        for (int i = 0; i < totalThreads; i++) {
            ResponseEntity<String> res = futures.get(i).get(15, TimeUnit.SECONDS);
            boolean isFailingRequest = i < failingThreads;
            if (isFailingRequest) {
                if (res.getStatusCode() == HttpStatus.PAYMENT_REQUIRED) {
                    assertThat(res.getBody()).contains("PAYMENT_FAILED");
                    failingPayment++;
                } else if (res.getStatusCode() == HttpStatus.CONFLICT) {
                    assertThat(res.getBody()).contains("NOT_ENOUGH_SEATS");
                    failingNotEnough++;
                } else {
                    throw new AssertionError("Failing payment request should not succeed: " + res.getStatusCode());
                }
            } else {
                if (res.getStatusCode() == HttpStatus.CREATED) {
                    validCreated++;
                } else if (res.getStatusCode() == HttpStatus.CONFLICT) {
                    assertThat(res.getBody()).contains("NOT_ENOUGH_SEATS");
                    validNotEnough++;
                } else {
                    throw new AssertionError("Unexpected status for valid request: " + res.getStatusCode());
                }
            }
        }
        pool.shutdown();

        // Tất cả 6 ghế phải được đặt trọn vẹn cho 3 request hợp lệ (2 ghế/request), không bị 409 oan
        assertThat(validCreated).isEqualTo(3);
        assertThat(validNotEnough).isEqualTo(2);
        assertThat(failingPayment + failingNotEnough).isEqualTo(failingThreads);

        Showtime after = showtimeRepository.findById(showtime.getId()).orElseThrow();
        int soldSeats = countConfirmedSeatsForShowtime(showtime.getId());
        assertThat(after.getAvailableSeats()).isZero();
        assertThat(after.getAvailableSeats() + soldSeats).isEqualTo(initialSeats);
    }

    @Test
    void huyVeDongThoiChiHoanGheMotLan() throws Exception {
        Showtime showtime = createTestShowtime(80_000L, 10);
        BookingResponse created = restTemplate.postForEntity(
                "/api/bookings",
                Map.of("customerId", 2L, "showtimeId", showtime.getId(), "quantity", 3),
                BookingResponse.class).getBody();
        assertThat(created).isNotNull();

        int threads = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<ResponseEntity<String>>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return restTemplate.postForEntity("/api/bookings/" + created.id() + "/cancel", null, String.class);
            }));
        }

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        int ok = 0;
        int invalidState = 0;
        for (Future<ResponseEntity<String>> f : futures) {
            ResponseEntity<String> res = f.get(15, TimeUnit.SECONDS);
            if (res.getStatusCode() == HttpStatus.OK) {
                ok++;
            } else if (res.getStatusCode() == HttpStatus.CONFLICT) {
                assertThat(res.getBody()).contains("INVALID_STATE");
                invalidState++;
            } else {
                throw new AssertionError("Unexpected cancel status: " + res.getStatusCode());
            }
        }
        pool.shutdown();

        assertThat(ok).isEqualTo(1);
        assertThat(invalidState).isEqualTo(9);
        assertThat(showtimeRepository.findById(showtime.getId()).orElseThrow().getAvailableSeats()).isEqualTo(10);
    }
}
