package com.unical.view;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.Stop;

/** Shared pale campus-blue field and edge waves from the Phase 1 reference screens. */
public final class Phase1Backdrop extends Region {
    private final Canvas canvas = new Canvas();

    public Phase1Backdrop() {
        getChildren().add(canvas);
        setMouseTransparent(true);
    }

    @Override
    protected void layoutChildren() {
        double w = Math.max(1, getWidth()), h = Math.max(1, getHeight());
        canvas.setWidth(w);
        canvas.setHeight(h);
        canvas.relocate(0, 0);
        draw(w, h);
    }

    private void draw(double w, double h) {
        GraphicsContext g = canvas.getGraphicsContext2D();
        g.setFill(new LinearGradient(0, 0, w, h, false, CycleMethod.NO_CYCLE,
                new Stop(0, Color.web("#f8fbff")), new Stop(.58, Color.web("#eef5ff")),
                new Stop(1, Color.web("#ffffff"))));
        g.fillRect(0, 0, w, h);

        g.setFill(Color.web("#e5f0ff", .72));
        g.fillOval(w * .36, h * .22, w * .55, h * .62);

        g.beginPath();
        g.moveTo(0, 0); g.lineTo(w * .28, 0);
        g.bezierCurveTo(w * .20, h * .10, w * .06, h * .12, 0, h * .27);
        g.closePath();
        g.setFill(Color.web("#d9eaff", .88)); g.fill();
        g.beginPath();
        g.moveTo(0, 0); g.lineTo(w * .20, 0);
        g.bezierCurveTo(w * .12, h * .05, w * .03, h * .08, 0, h * .16);
        g.closePath();
        g.setFill(Color.web("#0676ff", .82)); g.fill();

        g.beginPath();
        g.moveTo(0, h * .88);
        g.bezierCurveTo(w * .17, h * .82, w * .29, h * .96, w * .48, h * .91);
        g.bezierCurveTo(w * .68, h * .85, w * .84, h * .98, w, h * .86);
        g.lineTo(w, h); g.lineTo(0, h); g.closePath();
        g.setFill(Color.web("#073788")); g.fill();
        g.beginPath();
        g.moveTo(0, h * .91);
        g.bezierCurveTo(w * .18, h * .87, w * .31, h * .98, w * .51, h * .92);
        g.bezierCurveTo(w * .70, h * .88, w * .87, h * .98, w, h * .90);
        g.lineTo(w, h); g.lineTo(0, h); g.closePath();
        g.setFill(Color.web("#048fff")); g.fill();
        g.beginPath();
        g.moveTo(0, h * .95);
        g.bezierCurveTo(w * .20, h * .91, w * .36, h * 1.01, w * .55, h * .95);
        g.bezierCurveTo(w * .72, h * .91, w * .89, h * .99, w, h * .94);
        g.lineTo(w, h); g.lineTo(0, h); g.closePath();
        g.setFill(Color.web("#0065f8")); g.fill();
    }
}
