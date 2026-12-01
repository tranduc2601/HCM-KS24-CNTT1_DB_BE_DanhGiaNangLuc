CREATE TABLE refunds (
    id         BIGINT AUTO_INCREMENT PRIMARY KEY,
    booking_id BIGINT       NOT NULL,
    amount     BIGINT       NOT NULL,
    reason     VARCHAR(200) NOT NULL,
    status     VARCHAR(10)  NOT NULL DEFAULT 'PENDING',
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_refunds_booking UNIQUE (booking_id),
    CONSTRAINT fk_refunds_booking FOREIGN KEY (booking_id) REFERENCES bookings (id),
    CONSTRAINT ck_refunds_amount  CHECK (amount > 0),
    CONSTRAINT ck_refunds_status  CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
);
