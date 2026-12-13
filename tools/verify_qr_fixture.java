import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.EncodeHintType;
import com.google.zxing.MultiFormatWriter;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.imageio.ImageIO;

// Test-only dependency: com.google.zxing:core:3.5.4. No Android app dependency.
final class VerifyQrFixture {
    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Expected output directory");
        Path dir = Files.createDirectories(Path.of(args[0]));
        String url = "https://cartascan.invalid/prova-qr";
        String message = "CartaScan prova QR - citt\u00e0 42";
        BufferedImage link = code(url, BarcodeFormat.QR_CODE);
        BufferedImage text = code(message, BarcodeFormat.QR_CODE);
        if (!url.equals(qrText(link)) || !message.equals(qrText(text))) {
            throw new IllegalStateException("Generated QR fixture did not round-trip");
        }
        write(dir, "qr-url.png", link);
        write(dir, "qr-text.png", text);
        write(dir, "not-qr.png", code("CARTASCAN42", BarcodeFormat.CODE_128));
        BufferedImage gallery = new BufferedImage(1320, 480, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = gallery.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, gallery.getWidth(), gallery.getHeight());
            g.drawImage(link, 0, 30, null);
            g.drawImage(text, 450, 30, null);
            g.drawImage(link, 900, 30, null);
        } finally {
            g.dispose();
        }
        write(dir, "qr-duplicates.png", gallery);
        System.out.println("PASS: text and URL QR fixtures round-trip in an independent reader.");
        System.out.println("On Android while offline: URL should display as text, not open a browser.");
        System.out.println("Duplicate fixture: exactly two distinct values. CODE_128: no QR.");
    }

    private static BufferedImage code(String text, BarcodeFormat format) throws Exception {
        BitMatrix bits = new MultiFormatWriter().encode(text, format, 420, 420,
                Map.of(EncodeHintType.CHARACTER_SET, "UTF-8"));
        BufferedImage image = new BufferedImage(bits.getWidth(), bits.getHeight(), BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < bits.getHeight(); y++) {
            for (int x = 0; x < bits.getWidth(); x++) image.setRGB(x, y, bits.get(x, y) ? 0 : 0xffffff);
        }
        return image;
    }

    private static String qrText(BufferedImage image) throws Exception {
        int w = image.getWidth(), h = image.getHeight();
        return new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(
                new RGBLuminanceSource(w, h, image.getRGB(0, 0, w, h, null, 0, w))))).getText();
    }

    private static void write(Path dir, String file, BufferedImage image) throws Exception {
        if (!ImageIO.write(image, "png", dir.resolve(file).toFile())) {
            throw new IllegalStateException("Missing PNG writer");
        }
    }
}
