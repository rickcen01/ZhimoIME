package dev.zhimo.ime;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;

final class OcrChecks {
    static String run(Context context) throws Exception {
        Bitmap crop = Bitmap.createBitmap(730, 200, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(crop);
            canvas.drawColor(Color.WHITE);
            Paint font = new Paint(Paint.ANTI_ALIAS_FLAG);
            font.setColor(Color.BLACK);
            font.setTextSize(48);
            canvas.drawText("中文识别", 35, 77, font);
            canvas.drawText("OFFLINE 2026", 35, 155, font);
            String result = OfflineOcr.recognize(context, crop).replaceAll("\\s+", "");
            if (!result.contains("中文识别") || !result.contains("OFFLINE2026")) {
                throw new AssertionError("Bilingual OCR fixture mismatch: " + result);
            }
        } finally { crop.recycle(); }
        return "PASS offline simplified Chinese and English recognition";
    }
}
