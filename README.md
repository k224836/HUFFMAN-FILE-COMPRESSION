# Huffman File Compression (Java)

A command-line file compression and decompression program based on **Huffman coding**. The project demonstrates a greedy compression algorithm and uses an array-backed **MinHeap** to build a Huffman tree efficiently.

## Data structures and algorithm

- **Node:** Represents a Huffman-tree node. Leaf nodes store a byte value and its frequency; internal nodes store the combined frequency and links to their children.
- **MinHeap:** A binary min-heap that keeps the least-frequent node at its root.
- **Huffman tree:** Repeatedly combines the two nodes with the lowest frequencies until one root remains.
- **buildCode:** Recursively creates a lookup table. A left edge adds `0`; a right edge adds `1`.

## Features

- Compresses and expands files using Huffman coding.
- Writes a compact **binary archive**, rather than a text file containing `0` and `1` characters.
- Stores the original length and byte-frequency table in the archive, so decompression works in a separate program run.
- Supports empty files, one-symbol files, UTF-8 text, and arbitrary binary files.
- Uses deterministic tie-breaking when node frequencies are equal.
- Uses only the Java standard library; no external dependencies are required.

## Requirements

- JDK 11 or later.

## Compile

From the project root:

```bash
javac -d out src/Main.java
```

## Compress a file

```bash
java -cp out Main compress "Final Input.txt" "Final Output.huff"
```

General form:

```bash
java -cp out Main compress <input-file> <archive-file>
```

## Expand an archive

```bash
java -cp out Main expand "Final Output.huff" "Final Restored.txt"
```

General form:

```bash
java -cp out Main expand <archive-file> <output-file>
```

The decompressed file is byte-for-byte identical to the original input file.

## Archive format

The archive contains a 4-byte format marker (`HUF1`), an 8-byte original file length, 256 4-byte byte-frequency values, and then the Huffman bitstream. Bits are packed into bytes, most-significant bit first. Padding bits in the final byte are ignored based on the original length and frequency table.

The header adds a small fixed overhead, so very small files may produce a larger archive. This is expected for a simple self-contained Huffman format.

## Project structure

```text
Huffman-File-Compression/
├── src/
│   └── Main.java
├── README.md
└── .gitignore
```

## Note

The implementation uses a 256-symbol alphabet (byte values 0–255). Text files are compressed as their encoded bytes, which allows the original bytes—including UTF-8 text—to be restored exactly. This is an educational implementation and is not intended to replace production-grade archival formats.
