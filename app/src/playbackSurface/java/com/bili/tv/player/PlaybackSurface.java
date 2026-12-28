package com.bili.tv.player;

import android.content.Context;
import android.os.Build;
import android.view.SurfaceControl;
import android.view.SurfaceView;
import android.view.View;

/**
 * Releases the player before SurfaceView tears down the surface.
 *
 * Compiled against a stub that declares the hidden ViewRootImpl callbacks. On API 30+ the window
 * stop path is {@code surfaceDestroyed()} then {@code setWindowStopped()} then
 * {@code notifySurfaceDestroyed()}. Releasing first removes ExoPlayer's holder callback, so that
 * notification does not block the main thread on a surface detach. API 23 has no ViewRootImpl
 * callback; window visibility and detachment cover that path.
 */
final class PlaybackSurface extends SurfaceView {
    interface Callbacks {
        void onSurfaceLoss();

        void onSurfaceRestored();
    }

    private final Callbacks callbacks;

    PlaybackSurface(Context context, Callbacks callbacks) {
        super(context);
        this.callbacks = callbacks;
        if (Build.VERSION.SDK_INT >= 34) setSurfaceLifecycle(SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT);
        setClickable(false);
    }

    @Override
    public void surfaceDestroyed() {
        callbacks.onSurfaceLoss();
        if (Build.VERSION.SDK_INT < 30) return;
        try {
            super.surfaceDestroyed();
        } catch (NoSuchMethodError | IllegalAccessError error) {
            super.onWindowVisibilityChanged(getWindowVisibility());
        }
    }

    @Override
    public void surfaceCreated(SurfaceControl.Transaction transaction) {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                super.surfaceCreated(transaction);
            } catch (NoSuchMethodError | IllegalAccessError error) {
                super.onWindowVisibilityChanged(View.VISIBLE);
            }
        }
        callbacks.onSurfaceRestored();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        if (visibility != View.VISIBLE) callbacks.onSurfaceLoss();
        super.onWindowVisibilityChanged(visibility);
    }

    @Override
    protected void onDetachedFromWindow() {
        callbacks.onSurfaceLoss();
        super.onDetachedFromWindow();
    }
}
