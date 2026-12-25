package dacn.payment;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;

/** NAPAS QR IBFT to Account, with currency VND and an amount for this sale. */
public final class VietQr {
    private VietQr() { }

    public record Account(String bankName, String bin, String number, String holder) {
        public Account {
            bankName = bankName.strip();
            bin = bin.strip();
            number = number.strip();
            holder = holder.strip();
            if (bankName.isBlank() || holder.isBlank() || bankName.length() > 70 || holder.length() > 90
                    || bankName.chars().anyMatch(Character::isISOControl) || holder.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Nhập tên ngân hàng và chủ tài khoản nhận tiền.");
            }
            if (!bin.matches("[0-9]{6}")) throw new IllegalArgumentException("Mã BIN ngân hàng gồm 6 chữ số.");
            if (!number.matches("[0-9A-Za-z]{1,19}")) {
                throw new IllegalArgumentException("Số tài khoản gồm 1 đến 19 chữ hoặc số, không có khoảng trắng.");
            }
        }
    }

    public static String payload(Account account, long amount, String reference) {
        if (amount <= 0 || amount > 9_999_999_999_999L) {
            throw new IllegalArgumentException("Số tiền để tạo mã VietQR phải lớn hơn 0 và có tối đa 13 chữ số.");
        }
        if (!reference.matches("[A-Za-z0-9 ]{1,25}") || reference.isBlank()) {
            throw new IllegalArgumentException("Nội dung chuyển khoản gồm tối đa 25 chữ không dấu, số và khoảng trắng.");
        }
        String beneficiary = field("00", account.bin()) + field("01", account.number());
        String network = field("00", "A000000727") + field("01", beneficiary) + field("02", "QRIBFTTA");
        String fields = field("00", "01") + field("01", "12") + field("38", network) + field("53", "704")
                + field("54", Long.toString(amount)) + field("58", "VN") + field("62", field("08", reference)) + "6304";
        // CRC-16/CCITT-FALSE, covering the CRC tag and length as well as the preceding fields.
        int crc = 0xFFFF;
        for (byte value : fields.getBytes(StandardCharsets.US_ASCII)) {
            crc ^= (value & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                crc = ((crc << 1) ^ ((crc & 0x8000) != 0 ? 0x1021 : 0)) & 0xFFFF;
            }
        }
        return fields + HexFormat.of().withUpperCase().toHexDigits((short) crc);
    }

    private static String field(String id, String value) {
        return id + (value.length() < 10 ? "0" : "") + value.length() + value;
    }

    public static BufferedImage image(Account account, long amount, String reference) {
        String payload = payload(account, amount, reference);
        try {
            var pixels = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 240, 240,
                    Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M));
            BufferedImage image = new BufferedImage(pixels.getWidth(), pixels.getHeight(), BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < pixels.getHeight(); y++) {
                for (int x = 0; x < pixels.getWidth(); x++) {
                    image.setRGB(x, y, pixels.get(x, y) ? 0xFF000000 : 0xFFFFFFFF);
                }
            }
            return image;
        } catch (WriterException ex) {
            throw new IllegalStateException("Không tạo được ảnh VietQR.", ex);
        }
    }
}
