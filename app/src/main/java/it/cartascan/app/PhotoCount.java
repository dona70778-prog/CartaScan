package it.cartascan.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;

/** In-memory manual counting overlay. The image is never changed, shared, or saved here. */
final class PhotoCount {
    private static final int PAPER = Color.WHITE;
    private static final int INK = 0xff232831;
    private static final int MUTE = 0xffeff1f4;
    private PhotoCount() {}

    static AlertDialog show(Activity activity, Bitmap bitmap) {
        return show(activity, bitmap, null);
    }

    /** The caller owns bitmap; release it only after onClosed if no longer used elsewhere. */
    static AlertDialog show(Activity activity, Bitmap bitmap, Runnable onClosed) {
        if (bitmap == null || bitmap.isRecycled()) throw new IllegalArgumentException(L10n.t(activity,"Immagine non valida."));
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(activity, 16), 0, dp(activity, 16), dp(activity, 8));

        TextView caption = new TextView(activity);
        caption.setText(L10n.t(activity,"Conteggio manuale. Tocca un oggetto per marcarlo; ritocca il numero per toglierlo. Con due dita ingrandisci la foto."));
        caption.setTextColor(INK);
        body.addView(caption);

        TextView count = new TextView(activity);
        count.setTextColor(INK);
        count.setTypeface(null, Typeface.BOLD);
        count.setTextSize(20);
        count.setPadding(0, dp(activity, 6), 0, dp(activity, 6));
        count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        body.addView(count);

        CountView canvas = new CountView(activity, bitmap);
        int height = Math.min(dp(activity, 420), Math.max(dp(activity, 150),
                Math.round(activity.getResources().getDisplayMetrics().heightPixels * 0.47f)));
        body.addView(canvas, new LinearLayout.LayoutParams(-1, height));

        LinearLayout zoom = row(activity);
        Button smaller = button(activity, "âˆ’", L10n.t(activity,"Riduci ingrandimento"), () -> canvas.zoomBy(1f / 1.5f));
        Button larger = button(activity, "+", L10n.t(activity,"Aumenta ingrandimento"), () -> canvas.zoomBy(1.5f));
        Button fit = button(activity, L10n.t(activity,"Adatta foto"), null, canvas::fit);
        zoom.addView(smaller, share());
        zoom.addView(larger, share());
        zoom.addView(fit, share());
        body.addView(zoom);

        LinearLayout edits = row(activity);
        Button undo = button(activity, L10n.t(activity,"Annulla ultima"), null, canvas::undo);
        Button clear = button(activity, L10n.t(activity,"Azzera"), null, canvas::clear);
        edits.addView(undo, share());
        edits.addView(clear, share());
        body.addView(edits);
        canvas.changed = () -> {
            int markers = canvas.marks.size();
            count.setText(L10n.t(activity,"Oggetti segnati: ") + markers);
            undo.setEnabled(!canvas.history.isEmpty());
            clear.setEnabled(markers > 0);
        };
        canvas.changed.run();

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(L10n.t(activity,"Conta oggetti"))
                .setView(scroll)
                .setPositiveButton(L10n.t(activity,"Chiudi"), null)
                .create();
        dialog.setOnDismissListener(ignored -> {
            canvas.detachImage();
            if (onClosed != null) onClosed.run();
        });
        dialog.show();
        return dialog;
    }

    private static int dp(Context context, int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    private static Button button(Context context, String label, String description, Runnable click) {
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setMinHeight(dp(context, 48));
        button.setOnClickListener(v -> click.run());
        if (description != null) button.setContentDescription(description);
        return button;
    }

    private static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private static LinearLayout.LayoutParams share() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private static final class CountView extends View {
        private static final int MAX_MARKS = 1000;
        private static final int MAX_UNDO = 64;
        private static final float MAX_ZOOM = 6f;
        private final ArrayList<PointF> marks = new ArrayList<>();
        private final ArrayDeque<ArrayList<PointF>> history = new ArrayDeque<>();
        private final ScaleGestureDetector pinch;
        private final RectF photo = new RectF();
        private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint markerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int slop;
        private final float radius;
        private Bitmap bitmap;
        private float zoom = 1f, offsetX, offsetY;
        private float downX, downY, lastX, lastY;
        private boolean moved, pinched, disallowed;
        private Runnable changed;

        CountView(Context context, Bitmap bitmap) {
            super(context);
            this.bitmap = bitmap;
            setContentDescription(L10n.t(getContext(),"Foto da toccare per contare gli oggetti"));
            setClickable(true);
            slop = ViewConfiguration.get(context).getScaledTouchSlop();
            radius = dp(context, 13);
            markerPaint.setColor(INK);
            borderPaint.setColor(PAPER);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(dp(context, 2));
            labelPaint.setColor(PAPER);
            labelPaint.setTypeface(Typeface.DEFAULT_BOLD);
            labelPaint.setTextSize(dp(context, 11));
            labelPaint.setTextAlign(Paint.Align.CENTER);
            pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScaleBegin(ScaleGestureDetector d) {
                    pinched = true;
                    requestSwipeOwnership();
                    return true;
                }
                @Override public boolean onScale(ScaleGestureDetector d) {
                    scale(d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
        }

        void detachImage() {
            bitmap = null;
            marks.clear();
            history.clear();
        }

        @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            updatePhoto();
        }

        void fit() {
            zoom = 1f;
            offsetX = offsetY = 0;
            updatePhoto();
            invalidate();
        }

        void zoomBy(float factor) {
            scale(factor, getWidth() / 2f, getHeight() / 2f);
        }

        private void scale(float factor, float x, float y) {
            if (photo.isEmpty() || !Float.isFinite(factor) || factor <= 0f) return;
            float anchorX = clip((x - photo.left) / photo.width(), 0, 1);
            float anchorY = clip((y - photo.top) / photo.height(), 0, 1);
            zoom = clip(zoom * factor, 1f, MAX_ZOOM);
            updatePhoto();
            offsetX += x - (photo.left + photo.width() * anchorX);
            offsetY += y - (photo.top + photo.height() * anchorY);
            updatePhoto();
            invalidate();
        }

        private void updatePhoto() {
            if (bitmap == null || bitmap.isRecycled() || getWidth() == 0 || getHeight() == 0) {
                photo.setEmpty();
                return;
            }
            float base = Math.min((float) getWidth() / bitmap.getWidth(), (float) getHeight() / bitmap.getHeight());
            float width = bitmap.getWidth() * base * zoom;
            float height = bitmap.getHeight() * base * zoom;
            float boundX = Math.max(0, (width - getWidth()) / 2f);
            float boundY = Math.max(0, (height - getHeight()) / 2f);
            offsetX = clip(offsetX, -boundX, boundX);
            offsetY = clip(offsetY, -boundY, boundY);
            float left = (getWidth() - width) / 2f + offsetX;
            float top = (getHeight() - height) / 2f + offsetY;
            photo.set(left, top, left + width, top + height);
        }

        @Override protected void onDraw(Canvas draw) {
            super.onDraw(draw);
            draw.drawColor(MUTE);
            if (bitmap == null || bitmap.isRecycled() || photo.isEmpty()) return;
            draw.drawBitmap(bitmap, null, photo, imagePaint);
            float glyphOffset = -(labelPaint.ascent() + labelPaint.descent()) / 2f;
            for (int i = 0; i < marks.size(); i++) {
                PointF dot = marks.get(i);
                float x = photo.left + dot.x * photo.width();
                float y = photo.top + dot.y * photo.height();
                if (x + radius < 0 || x - radius > getWidth() || y + radius < 0 || y - radius > getHeight()) continue;
                draw.drawCircle(x, y, radius, markerPaint);
                draw.drawCircle(x, y, radius, borderPaint);
                draw.drawText(Integer.toString(i + 1), x, y + glyphOffset, labelPaint);
            }
        }

        private void requestSwipeOwnership() {
            if (!disallowed && getParent() != null) {
                getParent().requestDisallowInterceptTouchEvent(true);
                disallowed = true;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            switch (action) {
                case MotionEvent.ACTION_DOWN:
                    downX = lastX = event.getX();
                    downY = lastY = event.getY();
                    moved = pinched = false;
                    if (zoom > 1f) requestSwipeOwnership();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                    pinched = true;
                    requestSwipeOwnership();
                    break;
                default:
                    break;
            }
            pinch.onTouchEvent(event);
            switch (action) {
                case MotionEvent.ACTION_MOVE:
                    if (event.getPointerCount() == 1 && !pinched) {
                        float x = event.getX(), y = event.getY();
                        if (!moved && Math.hypot(x - downX, y - downY) > slop) moved = true;
                        if (moved && zoom > 1f) {
                            offsetX += x - lastX;
                            offsetY += y - lastY;
                            updatePhoto();
                            invalidate();
                        }
                        lastX = x;
                        lastY = y;
                    }
                    break;
                case MotionEvent.ACTION_UP:
                    if (!moved && !pinched && Math.hypot(event.getX() - downX, event.getY() - downY) <= slop
                            && changeMark(event.getX(), event.getY())) performClick();
                    releaseSwipe();
                    break;
                case MotionEvent.ACTION_CANCEL:
                    releaseSwipe();
                    break;
                default:
                    break;
            }
            return true;
        }

        private void releaseSwipe() {
            if (disallowed && getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
            disallowed = false;
        }

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }

        private boolean changeMark(float x, float y) {
            if (photo.isEmpty() || !photo.contains(x, y)) return false;
            int closest = -1;
            double distance = radius * radius;
            for (int i = 0; i < marks.size(); i++) {
                PointF dot = marks.get(i);
                double dx = photo.left + dot.x * photo.width() - x;
                double dy = photo.top + dot.y * photo.height() - y;
                double d = dx * dx + dy * dy;
                if (d <= distance) { distance = d; closest = i; }
            }
            if (closest < 0 && marks.size() >= MAX_MARKS) {
                announceForAccessibility(L10n.t(getContext(),"Raggiunto il limite di mille marcatori."));
                return false;
            }
            remember();
            if (closest >= 0) marks.remove(closest);
            else marks.add(new PointF((x - photo.left) / photo.width(), (y - photo.top) / photo.height()));
            notifyChange();
            return true;
        }

        private void remember() {
            if (history.size() >= MAX_UNDO) history.removeFirst();
            history.addLast(new ArrayList<>(marks));
        }

        void undo() {
            if (history.isEmpty()) return;
            marks.clear();
            marks.addAll(history.removeLast());
            notifyChange();
        }

        void clear() {
            if (marks.isEmpty()) return;
            remember();
            marks.clear();
            notifyChange();
        }

        private void notifyChange() {
            invalidate();
            if (changed != null) changed.run();
        }

        private static float clip(float x, float min, float max) {
            return Math.max(min, Math.min(max, x));
        }
    }
}
