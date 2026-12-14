import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * Huffman file compressor and decompressor.
 *
 * The implementation keeps the original project's core data structures:
 * a MinHeap, Huffman Nodes, greedy tree construction, and recursive code
 * generation. The archive stores the frequency table so it can be decoded
 * independently in a later program run.
 */
public final class Main {
    private static final int RADIX = 256;
    private static final int MAGIC = 0x48554631; // ASCII "HUF1"
    private static final String DEFAULT_INPUT = "Final Input.txt";
    private static final String DEFAULT_ARCHIVE = "Final Output.huff";
    private static final String DEFAULT_EXPANDED = "Final Restored.txt";

    private Main() {
        // Utility class.
    }

    public static void main(String[] args) {
        try {
            if (args.length == 0) {
                System.out.println("Huffman File Compression");
                System.out.println("Usage:");
                System.out.println("  java Main compress <input-file> <archive-file>");
                System.out.println("  java Main expand   <archive-file> <output-file>");
                System.out.println();
                System.out.println("Example using the default project filenames:");
                System.out.println("  java Main compress \"" + DEFAULT_INPUT + "\" \"" + DEFAULT_ARCHIVE + "\"");
                System.out.println("  java Main expand \"" + DEFAULT_ARCHIVE + "\" \"" + DEFAULT_EXPANDED + "\"");
                return;
            }

            if (args.length != 3) {
                throw new IllegalArgumentException("Expected a command and two file paths. Run without arguments to see usage.");
            }

            String command = args[0].trim().toLowerCase();
            Path input = Paths.get(args[1]);
            Path output = Paths.get(args[2]);

            switch (command) {
                case "compress":
                    compress(input, output);
                    System.out.println("Compression completed: " + output.toAbsolutePath());
                    break;
                case "expand":
                case "decompress":
                    expand(input, output);
                    System.out.println("Expansion completed: " + output.toAbsolutePath());
                    break;
                default:
                    throw new IllegalArgumentException("Unknown command: " + command + ". Use compress or expand.");
            }
        } catch (Exception ex) {
            System.err.println("Error: " + ex.getMessage());
            System.exit(1);
        }
    }

    /** Compresses a file into a self-contained Huffman archive. */
    public static void compress(Path inputFile, Path archiveFile) throws IOException {
        if (inputFile == null || archiveFile == null) {
            throw new IllegalArgumentException("Input and output paths are required.");
        }
        if (!Files.isRegularFile(inputFile)) {
            throw new IOException("Input file does not exist or is not a regular file: " + inputFile);
        }

        byte[] input = Files.readAllBytes(inputFile);
        int[] frequencies = new int[RADIX];
        for (byte value : input) {
            frequencies[value & 0xFF]++;
        }

        Node root = buildTrie(frequencies);
        String[] codeTable = new String[RADIX];
        if (root != null) {
            buildCode(codeTable, root, "");
        }

        Path parent = archiveFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (OutputStream fileOut = new BufferedOutputStream(Files.newOutputStream(archiveFile));
             DataOutputStream headerOut = new DataOutputStream(fileOut)) {
            headerOut.writeInt(MAGIC);
            headerOut.writeLong(input.length);
            for (int frequency : frequencies) {
                headerOut.writeInt(frequency);
            }
            headerOut.flush();

            BitOutputStream bitOut = new BitOutputStream(fileOut);
            for (byte value : input) {
                String code = codeTable[value & 0xFF];
                for (int i = 0; i < code.length(); i++) {
                    bitOut.writeBit(code.charAt(i) == '1');
                }
            }
            bitOut.finish();
        }
    }

    /** Expands a Huffman archive back into the exact original bytes. */
    public static void expand(Path archiveFile, Path outputFile) throws IOException {
        if (archiveFile == null || outputFile == null) {
            throw new IllegalArgumentException("Archive and output paths are required.");
        }
        if (!Files.isRegularFile(archiveFile)) {
            throw new IOException("Archive file does not exist or is not a regular file: " + archiveFile);
        }

        Path parent = outputFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (InputStream rawIn = new BufferedInputStream(Files.newInputStream(archiveFile));
             DataInputStream dataIn = new DataInputStream(rawIn)) {
            int magic;
            try {
                magic = dataIn.readInt();
            } catch (EOFException ex) {
                throw new IOException("The archive is empty or truncated.", ex);
            }
            if (magic != MAGIC) {
                throw new IOException("Invalid archive format: expected HUF1 header.");
            }

            long originalLength = dataIn.readLong();
            if (originalLength < 0 || originalLength > Integer.MAX_VALUE) {
                throw new IOException("Unsupported or invalid original file length: " + originalLength);
            }

            int[] frequencies = new int[RADIX];
            long frequencyTotal = 0;
            for (int i = 0; i < RADIX; i++) {
                frequencies[i] = dataIn.readInt();
                if (frequencies[i] < 0) {
                    throw new IOException("Invalid negative frequency in archive.");
                }
                frequencyTotal += frequencies[i];
            }
            if (frequencyTotal != originalLength) {
                throw new IOException("Corrupt archive: frequency table does not match original length.");
            }

            Node root = buildTrie(frequencies);
            try (OutputStream output = new BufferedOutputStream(Files.newOutputStream(outputFile))) {
                if (originalLength == 0) {
                    return;
                }
                if (root == null) {
                    throw new IOException("Corrupt archive: missing Huffman tree.");
                }

                if (root.isLeaf()) {
                    for (long i = 0; i < originalLength; i++) {
                        output.write(root.symbol);
                    }
                    return;
                }

                BitInputStream bitIn = new BitInputStream(dataIn);
                long written = 0;
                Node current = root;
                while (written < originalLength) {
                    int bit = bitIn.readBit();
                    if (bit == -1) {
                        throw new IOException("Corrupt archive: compressed data ended before decoding was complete.");
                    }
                    current = (bit == 0) ? current.left : current.right;
                    if (current == null) {
                        throw new IOException("Corrupt archive: invalid Huffman code.");
                    }
                    if (current.isLeaf()) {
                        output.write(current.symbol);
                        written++;
                        current = root;
                    }
                }
            }
        }
    }

    /** Builds a Huffman tree by repeatedly joining the two least-frequent nodes. */
    private static Node buildTrie(int[] frequencies) {
        MinHeap<Node> heap = new MinHeap<>(2 * RADIX);
        for (int symbol = 0; symbol < RADIX; symbol++) {
            if (frequencies[symbol] > 0) {
                heap.insert(new Node(symbol, frequencies[symbol], null, null));
            }
        }

        if (heap.isEmpty()) {
            return null;
        }

        while (heap.size() > 1) {
            Node left = heap.delMin();
            Node right = heap.delMin();
            heap.insert(new Node(-1, left.frequency + right.frequency, left, right));
        }
        return heap.delMin();
    }

    /** Recursively generates a binary code for every leaf in the Huffman tree. */
    private static void buildCode(String[] table, Node node, String prefix) {
        if (node.isLeaf()) {
            // A one-symbol input still needs a non-empty code.
            table[node.symbol] = prefix.isEmpty() ? "0" : prefix;
            return;
        }
        buildCode(table, node.left, prefix + '0');
        buildCode(table, node.right, prefix + '1');
    }

    private static final class Node implements Comparable<Node> {
        private final int symbol; // 0..255 for leaves; -1 for internal nodes
        private final int frequency;
        private final Node left;
        private final Node right;

        private Node(int symbol, int frequency, Node left, Node right) {
            this.symbol = symbol;
            this.frequency = frequency;
            this.left = left;
            this.right = right;
        }

        private boolean isLeaf() {
            return left == null && right == null;
        }

        @Override
        public int compareTo(Node other) {
            int byFrequency = Integer.compare(frequency, other.frequency);
            if (byFrequency != 0) {
                return byFrequency;
            }
            return Integer.compare(minSymbol(this), minSymbol(other));
        }

        private static int minSymbol(Node node) {
            if (node.isLeaf()) {
                return node.symbol;
            }
            return Math.min(minSymbol(node.left), minSymbol(node.right));
        }
    }

    /** Array-backed binary min-heap used by Huffman tree construction. */
    private static final class MinHeap<Key extends Comparable<Key>> {
        private final Key[] heap;
        private int size;

        @SuppressWarnings({"unchecked", "rawtypes"})
        private MinHeap(int capacity) {
            heap = (Key[]) new Comparable[capacity + 1];
        }

        private int size() {
            return size;
        }

        private boolean isEmpty() {
            return size == 0;
        }

        private void insert(Key key) {
            if (size == heap.length - 1) {
                throw new IllegalStateException("MinHeap capacity exceeded.");
            }
            heap[++size] = key;
            swim(size);
        }

        private Key delMin() {
            if (isEmpty()) {
                throw new IllegalStateException("Cannot remove from an empty MinHeap.");
            }
            Key minimum = heap[1];
            exchange(1, size);
            heap[size] = null;
            size--;
            if (size > 0) {
                sink(1);
            }
            return minimum;
        }

        private void swim(int index) {
            while (index > 1 && less(index, index / 2)) {
                exchange(index, index / 2);
                index /= 2;
            }
        }

        private void sink(int index) {
            while (2 * index <= size) {
                int child = 2 * index;
                if (child < size && less(child + 1, child)) {
                    child++;
                }
                if (!less(child, index)) {
                    break;
                }
                exchange(index, child);
                index = child;
            }
        }

        private boolean less(int first, int second) {
            return heap[first].compareTo(heap[second]) < 0;
        }

        private void exchange(int first, int second) {
            Key temporary = heap[first];
            heap[first] = heap[second];
            heap[second] = temporary;
        }
    }

    /** Writes individual bits most-significant-bit first. */
    private static final class BitOutputStream {
        private final OutputStream output;
        private int currentByte;
        private int bitCount;

        private BitOutputStream(OutputStream output) {
            this.output = output;
        }

        private void writeBit(boolean bit) throws IOException {
            currentByte = (currentByte << 1) | (bit ? 1 : 0);
            bitCount++;
            if (bitCount == 8) {
                output.write(currentByte);
                currentByte = 0;
                bitCount = 0;
            }
        }

        private void finish() throws IOException {
            if (bitCount > 0) {
                currentByte <<= (8 - bitCount);
                output.write(currentByte);
                currentByte = 0;
                bitCount = 0;
            }
            output.flush();
        }
    }

    /** Reads individual bits most-significant-bit first. */
    private static final class BitInputStream {
        private final InputStream input;
        private int currentByte;
        private int bitsRemaining;

        private BitInputStream(InputStream input) {
            this.input = input;
        }

        private int readBit() throws IOException {
            if (bitsRemaining == 0) {
                currentByte = input.read();
                if (currentByte == -1) {
                    return -1;
                }
                bitsRemaining = 8;
            }
            bitsRemaining--;
            return (currentByte >>> bitsRemaining) & 1;
        }
    }
}
