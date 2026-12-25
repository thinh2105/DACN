package dacn;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import dacn.payment.VietQr;
import dacn.payment.VietQr.Account;

public final class VietQrTest {
    private VietQrTest() { }

    public static void main(String[] args) throws Exception {
        // Fixed test vector with synthetic routing and beneficiary fields.
        Account example = new Account("Ngân hàng mẫu", "000000", "000000000001", "Chủ tài khoản mẫu");
        String standard = "00020101021238560010A0000007270126000600000001120000000000010208QRIBFTTA"
                + "53037045405790005802VN62220818Ung Ho Quy Vac Xin6304CE23";
        if (!VietQr.payload(example, 79_000, "Ung Ho Quy Vac Xin").equals(standard)) {
            throw new AssertionError("VietQR fields or checksum differ from the fixed test vector");
        }

        Account account = new Account("Ngân hàng thử", "000000", "0000800100", "Người nhận thử");
        String reference = "MM123ABC";
        String payload = VietQr.payload(account, 44_000, reference);
        var image = VietQr.image(account, 44_000, reference);
        int size = image.getWidth();
        var source = new RGBLuminanceSource(size, size, image.getRGB(0, 0, size, size, null, 0, size));
        String decoded = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(source))).getText();
        if (!payload.equals(decoded) || !decoded.contains("53037045405440005802VN")
                || !decoded.contains("01100000800100") || !decoded.contains("62120808" + reference)) {
            throw new AssertionError("Wrong amount, account or reference in the QR image");
        }
        try {
            VietQr.payload(account, 0, reference);
            throw new AssertionError("A zero amount must not generate a bank transfer");
        } catch (IllegalArgumentException expected) { }
        System.out.println("PASS: VietQR reference payload, image decoding, amount, leading zeros and zero-total handling.");
    }
}
