package org.hl7.fhir.services.validation;

/**
 * The facts about the content of an attachment that the validator checks: how many bytes there are, and their SHA-1,
 * or why there's nothing to check. Getting them means decoding all of Attachment.data, or fetching Attachment.url,
 * and the same element is validated once per profile, so the validator works them out once and remembers them:
 * <ul>
 *   <li>what came from fetching a url (http:, https: and file:) is kept in the session, by url (see
 *       ValidatorSession.getAttachmentContents())</li>
 *   <li>everything else - Attachment.data, and the urls that aren't fetched - is kept for the call, in the
 *       validation frame, by element</li>
 * </ul>
 * The content itself is deliberately not retained - attachments can be very large.
 * <p>
 * Instances can't be changed once made, so they can be read from any number of threads.
 */
public class AttachmentContent {

  private static final AttachmentContent NONE = new AttachmentContent(false, 0, null, null, null, null);

  private final boolean hasContent;
  private final long length;
  private final byte[] sha1;
  private final String decodeError;
  private final String fetchError;
  private final String notALink;

  private AttachmentContent(boolean hasContent, long length, byte[] sha1, String decodeError, String fetchError, String notALink) {
    this.hasContent = hasContent;
    this.length = length;
    this.sha1 = sha1;
    this.decodeError = decodeError;
    this.fetchError = fetchError;
    this.notALink = notALink;
  }

  /** there's no content to check, and nothing to say about why */
  public static AttachmentContent none() {
    return NONE;
  }

  /**
   * @param sha1 the SHA-1 of the content, or null if it wasn't calculated
   */
  public static AttachmentContent content(long length, byte[] sha1) {
    return new AttachmentContent(true, length, sha1, null, null, null);
  }

  /** Attachment.data could not be decoded */
  public static AttachmentContent decodeError(String message) {
    return new AttachmentContent(false, 0, null, message, null, null);
  }

  /** Attachment.url should have been fetched, and couldn't be */
  public static AttachmentContent fetchError(String message) {
    return new AttachmentContent(false, 0, null, null, message, null);
  }

  /** Attachment.url names the content, but doesn't say where to get it (cid:, urn:uuid:, a relative reference) */
  public static AttachmentContent notALink(String url) {
    return new AttachmentContent(false, 0, null, null, null, url);
  }

  public boolean hasContent() {
    return hasContent;
  }

  public long getLength() {
    return length;
  }

  /** the SHA-1 of the content. Don't modify the array */
  public byte[] getSha1() {
    return sha1;
  }

  public boolean hasDecodeError() {
    return decodeError != null;
  }

  public String getDecodeError() {
    return decodeError;
  }

  public boolean hasFetchError() {
    return fetchError != null;
  }

  public String getFetchError() {
    return fetchError;
  }

  public boolean hasNotALink() {
    return notALink != null;
  }

  public String getNotALink() {
    return notALink;
  }
}
