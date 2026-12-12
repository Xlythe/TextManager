package com.xlythe.sms;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.xlythe.sms.adapter.ThreadAdapter;
import com.xlythe.textmanager.text.Thread;

import java.util.function.BooleanSupplier;

/** Row swipes start inside the pane and leave system edge gestures available. */
final class InboxSwipe extends ItemTouchHelper.Callback {
    enum Action {
        ARCHIVE(R.string.inbox_archive),
        DELETE(R.string.action_remove),
        MARK_READ(R.string.inbox_mark_read);

        private static final String PREFERENCES = "inbox";
        private static final String KEY = "swipe_action";
        @StringRes final int label;

        Action(@StringRes int label) {
            this.label = label;
        }

        static Action selected(Context context) {
            String selected = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                    .getString(KEY, ARCHIVE.name());
            for (Action action : values()) if (action.name().equals(selected)) return action;
            return ARCHIVE;
        }

        void select(Context context) {
            context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit()
                    .putString(KEY, name()).apply();
        }
    }

    interface Listener {
        void swiped(Thread thread, Action action, int position);
    }

    private final Context context;
    private final BooleanSupplier enabled;
    private final BooleanSupplier archive;
    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float inset;
    private boolean inside;
    private Action action;

    InboxSwipe(RecyclerView list, BooleanSupplier enabled, BooleanSupplier archive, Listener listener) {
        context = list.getContext();
        this.enabled = enabled;
        this.archive = archive;
        this.listener = listener;
        inset = 24 * list.getResources().getDisplayMetrics().density;
        paint.setTextSize(14 * list.getResources().getDisplayMetrics().scaledDensity);
        list.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
            @Override public boolean onInterceptTouchEvent(@NonNull RecyclerView recycler, @NonNull MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(recycler);
                    Insets edges = insets == null ? Insets.NONE : insets.getInsets(WindowInsetsCompat.Type.systemGestures());
                    inside = event.getX() >= Math.max(inset, edges.left)
                            && event.getX() < recycler.getWidth() - Math.max(inset, edges.right);
                    action = Action.selected(context);
                }
                return false;
            }
        });
        new ItemTouchHelper(this).attachToRecyclerView(list);
    }

    @Override public int getMovementFlags(@NonNull RecyclerView recycler, @NonNull RecyclerView.ViewHolder holder) {
        return makeMovementFlags(0, inside && enabled.getAsBoolean()
                && holder instanceof ThreadAdapter.ViewHolder ? ItemTouchHelper.START | ItemTouchHelper.END : 0);
    }

    @Override public boolean onMove(@NonNull RecyclerView recycler, @NonNull RecyclerView.ViewHolder source,
            @NonNull RecyclerView.ViewHolder target) {
        return false;
    }

    @Override public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
        listener.swiped(((ThreadAdapter.ViewHolder) holder).getThread(), action, holder.getBindingAdapterPosition());
    }

    @Override public void onChildDraw(@NonNull Canvas canvas, @NonNull RecyclerView recycler,
            @NonNull RecyclerView.ViewHolder holder, float shift, float dy, int state, boolean active) {
        if (state == ItemTouchHelper.ACTION_STATE_SWIPE && shift != 0 && action != null) {
            View row = holder.itemView;
            float left = shift > 0 ? row.getLeft() : row.getRight() + shift;
            float right = shift > 0 ? row.getLeft() + shift : row.getRight();
            canvas.save();
            canvas.clipRect(left, row.getTop(), right, row.getBottom());
            paint.setColor(ContextCompat.getColor(context, R.color.scheme_primary_container));
            canvas.drawRect(left, row.getTop(), right, row.getBottom(), paint);
            paint.setColor(ContextCompat.getColor(context, R.color.scheme_on_primary_container));
            paint.setTextAlign(shift > 0 ? Paint.Align.LEFT : Paint.Align.RIGHT);
            String label = context.getString(action == Action.ARCHIVE && archive.getAsBoolean()
                    ? R.string.inbox_unarchive : action.label);
            float centerY = (row.getTop() + row.getBottom() - paint.ascent() - paint.descent()) / 2;
            canvas.drawText(label, shift > 0 ? row.getLeft() + inset : row.getRight() - inset, centerY, paint);
            canvas.restore();
        }
        super.onChildDraw(canvas, recycler, holder, shift, dy, state, active);
    }
}
