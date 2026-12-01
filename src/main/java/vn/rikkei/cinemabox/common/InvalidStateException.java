package vn.rikkei.cinemabox.common;

/** Ném ra khi trạng thái bản ghi không hợp lệ cho thao tác hiện tại. GlobalExceptionHandler chuyển thành 409 INVALID_STATE. */
public class InvalidStateException extends RuntimeException {

    public InvalidStateException(String message) {
        super(message);
    }
}
