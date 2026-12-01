package vn.rikkei.cinemabox.showtime;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

public record ShowtimeResponse(
        Long id,
        String movieTitle,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
        LocalDateTime startTime,
        Long price,
        Integer availableSeats
) {

    public static ShowtimeResponse from(Showtime s) {
        return new ShowtimeResponse(
                s.getId(),
                s.getRoom() != null ? s.getRoom().getName() : null,
                s.getStartTime(),
                s.getPrice(),
                s.getAvailableSeats()
        );
    }
}
