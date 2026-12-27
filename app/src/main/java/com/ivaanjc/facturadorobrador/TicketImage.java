package com.ivaanjc.facturadorobrador;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.io.ByteArrayOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Dibuja el ticket como imagen de 512 px de ancho. La Epson TM-T20 usa
 * papel de 80 mm pero su area imprimible real es de unos 72 mm, asi que
 * todo el contenido cabe dentro de ese ancho con margen a ambos lados.
 * que es lo que se envia al puente de impresora del ordenador.
 */
final class TicketImage {
    private static final int WIDTH = 512;
    private static final float MARGIN = 20f;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Canvas canvas;
    private float y;

    byte[] renderPng(boolean esFactura, String numDoc, String emisor, Cliente cliente,
                     List<Item> items, Bitmap logo) {
        double base = 0;
        double totalIva = 0;
        Map<Integer, Double> ivaDesglose = new TreeMap<>();
        for (Item item : items) {
            base += item.subtotal();
            totalIva += item.subtotal() * item.iva / 100.0;
            ivaDesglose.merge(item.iva, item.subtotal(), Double::sum);
        }
        double total = base + totalIva;

        // Alto generoso y luego recortamos al contenido real.
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, 2400, Bitmap.Config.ARGB_8888);
        canvas = new Canvas(bitmap);
        canvas.drawColor(Color.WHITE);
        y = 24;

        if (logo != null) {
            float targetHeight = 165;
            float targetWidth = logo.getWidth() * (targetHeight / logo.getHeight());
            float left = (WIDTH - targetWidth) / 2f;
            paint.setFilterBitmap(true);
            canvas.drawBitmap(logo, null, new RectF(left, y, left + targetWidth, y + targetHeight), paint);
            y += targetHeight + 42;
        }

        setFont(29, true);
        String titulo = esFactura ? "FACTURA SIMPLIFICADA" : "TICKET DE VENTA";
        for (String linea : wrap(titulo, WIDTH - MARGIN * 2)) {
            drawCentered(linea);
            y += 36;
        }
        setFont(26, true);
        drawCentered(numDoc);
        y += 34;
        setFont(22, false);
        String fecha = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.getDefault()).format(new Date());
        drawCentered("Fecha: " + fecha);
        y += 40;

        setFont(20, false);
        drawWrapped(emisor, 29);
        y += 10;

        if (esFactura && cliente != null && cliente.nombre != null && !cliente.nombre.trim().isEmpty()) {
            line();
            y += 30;
            setFont(23, true);
            canvas.drawText("CLIENTE", MARGIN, y, paint);
            y += 30;
            setFont(23, false);
            drawWrapped(cliente.nombre + "\nNIF/CIF: " + cliente.nif + "\nDir: " + cliente.domicilio, 29);
            y += 10;
        }

        line();
        y += 32;
        setFont(22, true);
        canvas.drawText("Articulo", MARGIN, y, paint);
        drawRight("Cant", 305, y);
        drawRight("Precio", 395, y);
        drawRight("Total", WIDTH - MARGIN, y);
        y += 14;
        line();
        y += 34;

        setFont(23, false);
        for (Item item : items) {
            List<String> lines = wrap(item.desc, 205);
            float rowY = y;
            for (int i = 0; i < lines.size(); i++) {
                canvas.drawText(lines.get(i), MARGIN, rowY + i * 29, paint);
            }
            drawRight(String.format(Locale.US, "%.1f", item.cant), 305, rowY);
            drawRight(String.format(Locale.US, "%.2f", item.precio), 395, rowY);
            drawRight(String.format(Locale.US, "%.2f", item.total()), WIDTH - MARGIN, rowY);
            y += Math.max(34, lines.size() * 29 + 6);
        }

        y += 6;
        line();
        y += 38;
        setFont(24, false);
        drawTotalRow("Base Imponible:", String.format(Locale.US, "%.2f EUR", base));
        drawTotalRow("Cuota IVA:", String.format(Locale.US, "%.2f EUR", totalIva));
        setFont(31, true);
        drawTotalRow("TOTAL:", String.format(Locale.US, "%.2f EUR", total));

        setFont(23, false);
        for (Map.Entry<Integer, Double> entry : ivaDesglose.entrySet()) {
            double cuota = entry.getValue() * entry.getKey() / 100.0;
            drawWrapped(String.format(Locale.US, "IVA %d%%: Base %.2f | Cuota %.2f",
                    entry.getKey(), entry.getValue(), cuota), 27);
        }

        y += 24;
        setFont(23, false);
        paint.setTypeface(Typeface.create("sans-serif", Typeface.ITALIC));
        drawCentered("Gracias por su visita");
        y += 70;

        int height = Math.min(bitmap.getHeight(), Math.max(200, (int) y));
        Bitmap cropped = Bitmap.createBitmap(bitmap, 0, 0, WIDTH, height);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        cropped.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    private void drawTotalRow(String label, String value) {
        canvas.drawText(label, MARGIN, y, paint);
        drawRight(value, WIDTH - MARGIN, y);
        y += 37;
    }

    private void line() {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(Color.rgb(90, 90, 90));
        canvas.drawLine(MARGIN, y, WIDTH - MARGIN, y, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void setFont(float size, boolean bold) {
        paint.setTextSize(size);
        paint.setColor(Color.BLACK);
        paint.setStyle(Paint.Style.FILL);
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
    }

    private void drawCentered(String text) {
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(text, WIDTH / 2f, y, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawRight(String text, float rightX, float baselineY) {
        paint.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(text, rightX, baselineY, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawWrapped(String text, float lineHeight) {
        for (String paragraph : text.split("\n", -1)) {
            if (paragraph.isEmpty()) {
                y += lineHeight;
                continue;
            }
            for (String line : wrap(paragraph, WIDTH - MARGIN * 2)) {
                canvas.drawText(line, MARGIN, y, paint);
                y += lineHeight;
            }
        }
    }

    private List<String> wrap(String text, float maxWidth) {
        List<String> lines = new ArrayList<>();
        String safe = text == null ? "" : text.trim();
        if (safe.isEmpty()) {
            lines.add("");
            return lines;
        }
        String current = "";
        for (String word : safe.split("\\s+")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate;
            } else {
                lines.add(current);
                current = word;
            }
            while (paint.measureText(current) > maxWidth && current.length() > 1) {
                int cut = current.length() - 1;
                while (cut > 1 && paint.measureText(current.substring(0, cut)) > maxWidth) cut--;
                lines.add(current.substring(0, cut));
                current = current.substring(cut);
            }
        }
        if (!current.isEmpty()) lines.add(current);
        return lines;
    }
}
