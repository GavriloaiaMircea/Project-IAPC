package com.edupulse.ingestdynamic.extract;

import com.edupulse.ingestcommon.chunk.PageText;

import java.util.List;

/**
 * Readable text of a fetched source, ready for chunking.
 *
 * @param format   detected (or expected) format
 * @param pages    text per page; web pages and Markdown have a single page
 * @param checksum SHA-256 of the raw bytes for PDFs, of the extracted text otherwise
 */
public record ExtractedContent(ContentFormat format, List<PageText> pages, String checksum) {
}
