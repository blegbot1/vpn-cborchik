package com.cyberportal.lite;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.view.View;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;

import com.cybportal.bs.ConnectRingView;
import com.cybportal.bs.NeonEdgeView;
import com.cybportal.bs.OrbitRingView;

public class AnimationsManager {
    private final MainActivity activity;
    private ValueAnimator ringPulse, statusPulse, brandGlow, idlePulse;
    private boolean ambientRunning;
    private TextView statusText, brandTitle;
    private ImageView middleCircle, outerCircle, powerHalo;
    private OrbitRingView orbitRing;
    private NeonEdgeView neonEdge;
    private ConnectRingView connectRing;
    private final AccelerateDecelerateInterpolator accDec = new AccelerateDecelerateInterpolator();
    private final OvershootInterpolator overshoot = new OvershootInterpolator(3f);

    public AnimationsManager(MainActivity activity) { this.activity = activity; }

    public void bindViews(TextView st, TextView bt, ImageView mc, ImageView oc,
                          ImageView ph, OrbitRingView or, NeonEdgeView ne, ConnectRingView cr) {
        statusText = st; brandTitle = bt; middleCircle = mc; outerCircle = oc;
        powerHalo = ph; orbitRing = or; neonEdge = ne; connectRing = cr;
    }

    public void startAmbient() { setAmbient(true); }
    public void startIdlePulse() { }
    public void stopIdlePulse() { }
    public void startBrandGlow() { }
    public void bouncePower(View v) { }
    public void setAmbient(boolean on) { ambientRunning = on; }
    public void setRingState(boolean on, boolean busy) { }
    public void cancelAll() { ambientRunning = false; }
}