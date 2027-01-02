package org.hl7.fhir.utilities.xml;

import java.io.EOFException;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Wraps the input of an XML pull parser so that a document that is cut off cannot make the parser loop forever.
 *
 * The xpp3 MXParser, once the root element is closed, treats the end of the input as a flag rather than as an
 * exception. Its loops over a comment or a processing instruction don't look at that flag, so a document that ends
 * inside one of those (after the root element) is read again and again, without end.
 *
 * This stream reports the end of the input in the usual way, and throws an EOFException if the reader keeps coming
 * back after that. The parser turns the EOFException into its normal exception (e.g. that the comment was not closed).
 * A parser that behaves reads the end of the input once or twice, so it never gets the exception.
 */
public class EndOfInputGuardInputStream extends FilterInputStream {

  // how often the end of the input can be read before it's an error. A well behaved reader gets there
  // once (a few times at the most, with buffering and decoding layers in between); a loop gets there without limit
  private static final int MAX_READS_AT_END = 16;

  private int readsAtEnd;

  public EndOfInputGuardInputStream(InputStream in) {
    super(in);
  }

  @Override
  public int read() throws IOException {
    return check(super.read());
  }

  @Override
  public int read(byte[] b, int off, int len) throws IOException {
    if (len == 0) {
      return super.read(b, off, len);
    }
    return check(super.read(b, off, len));
  }

  private int check(int res) throws EOFException {
    if (res == -1) {
      readsAtEnd++;
      if (readsAtEnd > MAX_READS_AT_END) {
        throw new EOFException("Unexpected end of input");
      }
    }
    return res;
  }

}
