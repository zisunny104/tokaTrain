package dev.toka.train;

import org.junit.Test;
import static org.junit.Assert.*;

public class GradeTest {
    @Test public void noseAndReversedSkinsTiltAlongTravel() {
        for (int sign : new int[]{1,-1}) {
            var p = new CarPath.Pose(0,0,0,0,1,sign * 0.25);
            assertEquals(-14 * sign, p.modelPitch(true));
            assertEquals(14 * sign, p.modelPitch(false));
        }
    }

    @Test public void bothDirectionsAcrossFlatRampAndFlat() {
        for (CarBody body : CarBody.values()) for (int step : new int[]{1,4,8})
            for (boolean reverse : new boolean[]{false,true}) check(body, step, reverse);
    }

    private void check(CarBody body, int step, boolean reverse) {
        CarPath path = new CarPath(body);
        for (int i = 0; i <= 360; i++) {
            int z = reverse ? 360-i : i;
            int n = Math.clamp(z-150, 0, 8*step);
            double y = 40 - n/step - (z >= 150 && n < 8*step && n%step == step-1 ? 0.5 : 0);
            path.add(new Line.Point(0, y, z));
        }
        double h = body.length/2.0;
        double maxGap = 0, maxLift = 0, maxPitchStep = 0, minRoom = 10, peak = 0;
        double[] last = new double[8];
        for (double head = 125; head < path.distance(355); head += 0.25) {
            double middle = head;
            CarPath.Pose ahead = null;
            for (int car = 0; car < last.length; car++) {
                var pose = path.atLength(middle);
                assertTrue((reverse ? 1 : -1) * pose.pitch() >= -1e-7);
                peak = Math.max(peak, Math.abs(pose.pitch()));
                maxPitchStep = Math.max(maxPitchStep, Math.abs(last[car] - pose.pitch()));
                last[car] = pose.pitch();
                for (double end : new double[]{-h,h}) {
                    double[] q = pose.point(end,0,0);
                    maxLift = Math.max(maxLift, q[1] - path.at(reverse ? 360-q[2] : q[2]).y());
                }
                if (ahead != null) {
                    double[] a = ahead.point(-h,0,0), b = pose.point(h,0,0);
                    maxGap = Math.max(maxGap, Math.abs(a[1]-b[1]));
                    minRoom = Math.min(minRoom, path.room(ahead,pose));
                    var joint = path.connector(ahead,pose);
                    assertEquals((a[1]+b[1])/2, joint.y(), 1e-7);
                    assertEquals((ahead.pitch()+pose.pitch())/2, joint.pitch(), 1e-7);
                }
                ahead = pose;
                if (car < 7) middle = path.follow(middle);
            }
        }
        System.out.printf("%s step=%d reverse=%s lift=%.4f gap=%.4f room=%.4f pitchStep=%.4f%n",
                body,step,reverse,maxLift,maxGap,minRoom,maxPitchStep);
        assertTrue(peak > 6);
        assertTrue(minRoom >= 0.049);
        assertTrue(maxGap < (step == 1 ? 1.01 : 0.105));
        assertTrue(maxLift < (step == 1 ? 0.65 : 0.11));
        assertTrue(maxPitchStep < 1.5);
    }
}
