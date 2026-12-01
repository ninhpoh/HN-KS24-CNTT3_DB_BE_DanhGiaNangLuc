package vn.rikkei.cinemabox.booking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.InvalidStateException;
import vn.rikkei.cinemabox.common.NotEnoughSeatsException;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

/**
 * Xử lý nghiệp vụ đặt vé và huỷ vé.
 * Dùng khoá bi quan (PESSIMISTIC_WRITE) trên bản ghi showtime để đảm bảo không bán vượt số ghế
 * khi có nhiều yêu cầu đồng thời, và dựa vào transaction rollback để hoàn tác khi thanh toán lỗi.
 */
@Service
public class BookingService {

    private static final String STATUS_CONFIRMED = "CONFIRMED";
    private static final String STATUS_CANCELLED = "CANCELLED";
    private static final String LEVEL_GOLD = "GOLD";

    private final BookingRepository bookingRepository;
    private final CustomerRepository customerRepository;
    private final ShowtimeRepository showtimeRepository;
    private final PaymentGateway paymentGateway;

    public BookingService(
            BookingRepository bookingRepository,
            CustomerRepository customerRepository,
            ShowtimeRepository showtimeRepository,
            PaymentGateway paymentGateway) {
        this.bookingRepository = bookingRepository;
        this.customerRepository = customerRepository;
        this.showtimeRepository = showtimeRepository;
        this.paymentGateway = paymentGateway;
    }

    @Transactional
    public BookingResponse createBooking(BookingRequest request) {
        Customer customer = customerRepository.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + request.customerId()));

        // Khoá hàng showtime (SELECT ... FOR UPDATE) trước khi kiểm tra và trừ ghế
        Showtime showtime = showtimeRepository.findByIdForUpdate(request.showtimeId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + request.showtimeId()));

        if (showtime.getAvailableSeats() < request.quantity()) {
            throw new NotEnoughSeatsException(
                    "Suất chiếu id=" + request.showtimeId() + " chỉ còn " + showtime.getAvailableSeats() + " ghế");
        }

        long totalAmount = calculateTotalAmount(showtime.getPrice(), request.quantity(), customer.getMemberLevel());

        showtime.setAvailableSeats(showtime.getAvailableSeats() - request.quantity());

        // Nếu cổng thanh toán ném PaymentFailedException (RuntimeException), transaction tự động rollback
        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(request.quantity());
        booking.setTotalAmount(totalAmount);
        booking.setStatus(STATUS_CONFIRMED);
        booking.setPaymentRef(paymentRef);

        Booking saved = bookingRepository.saveAndFlush(booking);
        return BookingResponse.from(saved);
    }

    @Transactional
    public BookingResponse cancelBooking(Long bookingId) {
        Booking booking = bookingRepository.findByIdForUpdate(bookingId)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + bookingId));

        if (!STATUS_CONFIRMED.equals(booking.getStatus())) {
            throw new InvalidStateException("Vé id=" + bookingId + " đang ở trạng thái " + booking.getStatus() + ", không thể huỷ");
        }

        Showtime showtime = showtimeRepository.findByIdForUpdate(booking.getShowtime().getId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + booking.getShowtime().getId()));

        booking.setStatus(STATUS_CANCELLED);
        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());

        return BookingResponse.from(booking);
    }

    private long calculateTotalAmount(long ticketPrice, int quantity, String memberLevel) {
        long rawAmount = ticketPrice * quantity;
        if (LEVEL_GOLD.equalsIgnoreCase(memberLevel)) {
            return BigDecimal.valueOf(rawAmount)
                    .multiply(BigDecimal.valueOf(95))
                    .divide(BigDecimal.valueOf(100), 0, RoundingMode.FLOOR)
                    .longValue();
        }
        return rawAmount;
    }
}
