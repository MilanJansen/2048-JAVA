package learning;

import game.RandomSource;
import java.io.*;
import java.util.Arrays;

/** Sparse one-hot board -> 48 ReLU units -> four action values. No board heuristics. */
public final class Network {
    public static final int LEVELS = 32, HIDDEN = 48;
    private static final int B1 = 16 * LEVELS * HIDDEN;
    private static final int W2 = B1 + HIDDEN;
    private static final int B2 = W2 + HIDDEN * 4;
    private static final int SIZE = B2 + 4;
    private final double[] weights = new double[SIZE];
    private final double[] first = new double[SIZE], second = new double[SIZE];
    private long updates;

    public Network(RandomSource random) {
        for (int i = 0; i < B1; i++) weights[i] = (random.nextDouble() * 2 - 1) * Math.sqrt(6.0 / 16);
        for (int i = W2; i < B2; i++) weights[i] = (random.nextDouble() * 2 - 1) * Math.sqrt(6.0 / HIDDEN);
    }
    private Network() {}

    private double[] hidden(byte[] board) {
        double[] result = new double[HIDDEN];
        System.arraycopy(weights, B1, result, 0, HIDDEN);
        for (int position = 0; position < 16; position++) {
            int start = (position * LEVELS + Math.min(LEVELS - 1, board[position])) * HIDDEN;
            for (int h = 0; h < HIDDEN; h++) result[h] += weights[start + h];
        }
        for (int h = 0; h < HIDDEN; h++) result[h] = Math.max(0, result[h]);
        return result;
    }

    public double[] predict(byte[] board) {
        double[] hidden = hidden(board);
        double[] out = Arrays.copyOfRange(weights, B2, B2 + 4);
        for (int h = 0; h < HIDDEN; h++)
            for (int a = 0; a < 4; a++) out[a] += hidden[h] * weights[W2 + h * 4 + a];
        return out;
    }

    /** Huber loss limits gradient spikes; targets/rewards themselves are never clipped. */
    public double fit(byte[][] boards, int[] actions, double[] targets) {
        return fit(boards, actions, targets, 1);
    }
    public double fit(byte[][] boards, int[] actions, double[] targets, double weight) {
        if (!Double.isFinite(weight) || weight <= 0 || weight > 2) throw new IllegalArgumentException("Invalid learning weight");
        double[] gradient = new double[SIZE];
        double loss = 0;
        for (int sample = 0; sample < boards.length; sample++) {
            byte[] board = boards[sample];
            int action = actions[sample];
            double[] hidden = hidden(board);
            double prediction = weights[B2 + action];
            for (int h = 0; h < HIDDEN; h++) prediction += hidden[h] * weights[W2 + h * 4 + action];
            double error = prediction - targets[sample];
            if (!Double.isFinite(error)) throw new IllegalStateException("Non-finite learning value");
            double absolute = Math.abs(error);
            loss += absolute <= 1 ? error * error / 2 : absolute - 0.5;
            double delta = weight * Math.max(-1, Math.min(1, error)) / boards.length;
            gradient[B2 + action] += delta;
            for (int h = 0; h < HIDDEN; h++) {
                gradient[W2 + h * 4 + action] += delta * hidden[h];
                if (hidden[h] == 0) continue;
                double hiddenDelta = delta * weights[W2 + h * 4 + action];
                gradient[B1 + h] += hiddenDelta;
                for (int p = 0; p < 16; p++) {
                    int index = (p * LEVELS + Math.min(LEVELS - 1, board[p])) * HIDDEN + h;
                    gradient[index] += hiddenDelta;
                }
            }
        }
        updates++;
        double firstCorrection = 1 - Math.pow(0.9, updates);
        double secondCorrection = 1 - Math.pow(0.999, updates);
        for (int i = 0; i < SIZE; i++) {
            first[i] = 0.9 * first[i] + 0.1 * gradient[i];
            second[i] = 0.999 * second[i] + 0.001 * gradient[i] * gradient[i];
            weights[i] -= 0.0003 * (first[i] / firstCorrection)
                    / (Math.sqrt(second[i] / secondCorrection) + 1e-8);
        }
        return loss / boards.length;
    }

    public void copyWeightsFrom(Network network) {
        System.arraycopy(network.weights, 0, weights, 0, SIZE);
    }
    public long updates() { return updates; }

    public void write(DataOutputStream out) throws IOException {
        out.writeLong(updates);
        for (double[] array : new double[][] {weights, first, second})
            for (double value : array) out.writeDouble(value);
    }
    public static Network read(DataInputStream in) throws IOException {
        Network network = new Network();
        network.updates = in.readLong();
        if (network.updates < 0) throw new IOException("Invalid update count");
        for (double[] array : new double[][] {network.weights, network.first, network.second}) {
            for (int i = 0; i < array.length; i++) {
                array[i] = in.readDouble();
                if (!Double.isFinite(array[i]) || (array == network.second && array[i] < 0))
                    throw new IOException("Invalid model weights");
            }
        }
        return network;
    }
}
