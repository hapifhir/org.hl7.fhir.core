package org.hl7.fhir.validation.instance.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.ArrayList;
import java.util.List;

import org.hl7.fhir.utilities.validation.ValidationMessage;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueSeverity;
import org.hl7.fhir.utilities.validation.ValidationMessage.IssueType;
import org.hl7.fhir.utilities.validation.ValidationMessage.Source;
import org.junit.jupiter.api.Test;

class MessagePositionIndexesTests {

  private final MessagePositionIndexes indexes = new MessagePositionIndexes();

  private static ValidationMessage message(String text, String location, IssueSeverity level) {
    return new ValidationMessage(Source.InstanceValidator, IssueType.INVALID, location, text, level);
  }

  private static List<ValidationMessage> listOf(ValidationMessage... messages) {
    return new ArrayList<>(List.of(messages));
  }

  // compares by identity: ValidationMessage.equals ignores the severity, so it cannot tell a replaced message from the original
  private static void assertSameMessages(List<ValidationMessage> messages, ValidationMessage... expected) {
    assertThat(messages).usingElementComparator((x, y) -> x == y ? 0 : 1).containsExactly(expected);
  }

  @Test
  void newMessagesAreAdded() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.ERROR);
    List<ValidationMessage> messages = listOf(a);
    ValidationMessage otherText = message("B", "Patient.name", IssueSeverity.ERROR);
    ValidationMessage otherLocation = message("A", "Patient.gender", IssueSeverity.ERROR);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(otherText, otherLocation));

    assertSameMessages(messages, a, otherText, otherLocation);
  }

  @Test
  void moreSevereMessageReplacesFirstMatch() {
    ValidationMessage first = message("A", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage second = message("A", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(first, second);
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(error));

    assertSameMessages(messages, error, second);
  }

  @Test
  void lessSevereMessageIsDropped() {
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);
    List<ValidationMessage> messages = listOf(error);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(message("A", "Patient.name", IssueSeverity.WARNING)));

    assertSameMessages(messages, error);
  }

  @Test
  void shrunkListIsRebuilt() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage b = message("B", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(a, b);
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(message("A", "Patient.name", IssueSeverity.WARNING)));

    messages.remove(a);
    ValidationMessage error = message("B", "Patient.name", IssueSeverity.ERROR);
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(error));

    assertSameMessages(messages, error);
  }

  @Test
  void listWithRemovedAndAddedMessagesIsRebuilt() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage b = message("B", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage c = message("C", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(a, b, c);
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(message("A", "Patient.name", IssueSeverity.WARNING)));

    // not shorter than before, but position 2 now holds a message the index has not seen
    messages.remove(c);
    ValidationMessage d = message("D", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage e = message("E", "Patient.name", IssueSeverity.WARNING);
    messages.add(d);
    messages.add(e);
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(message("D", "Patient.name", IssueSeverity.WARNING)));

    assertSameMessages(messages, a, b, d, e);
  }

  @Test
  void fullSizeLimitedListStillMergesDuplicates() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = new BoundedSizeList<>(listOf(a), 2);
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);
    ValidationMessage b = message("B", "Patient.name", IssueSeverity.WARNING);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(error, b));
    assertSameMessages(messages, error, b);

    // the list is full: a more severe duplicate still replaces, a new message exceeds the limit
    ValidationMessage bError = message("B", "Patient.name", IssueSeverity.ERROR);
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(bError));
    assertSameMessages(messages, error, bError);
    assertThatExceptionOfType(BoundedSizeList.BoundsExceededException.class)
      .isThrownBy(() -> indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(message("C", "Patient.name", IssueSeverity.ERROR))));
  }

  @Test
  void smallestListIndexIsEvicted() {
    List<ValidationMessage> large = listOf(message("A", "Patient.name", IssueSeverity.ERROR), message("B", "Patient.name", IssueSeverity.ERROR),
      message("C", "Patient.name", IssueSeverity.ERROR));
    List<ValidationMessage> empty = listOf();
    List<ValidationMessage> one = listOf(message("D", "Patient.name", IssueSeverity.ERROR));
    List<ValidationMessage> two = listOf(message("E", "Patient.name", IssueSeverity.ERROR), message("F", "Patient.name", IssueSeverity.ERROR));
    List<ValidationMessage> otherTwo = listOf(message("G", "Patient.name", IssueSeverity.ERROR), message("H", "Patient.name", IssueSeverity.ERROR));

    // merging into a list creates its index; large is the least recently used
    indexes.addMessagesReplaceExistingIfMoreSevere(large, listOf());
    indexes.addMessagesReplaceExistingIfMoreSevere(empty, listOf());
    indexes.addMessagesReplaceExistingIfMoreSevere(one, listOf());
    indexes.addMessagesReplaceExistingIfMoreSevere(two, listOf());
    indexes.addMessagesReplaceExistingIfMoreSevere(otherTwo, listOf());

    // the fifth index (MAX_INDEXES is 4) evicts the smallest list, not the least recently used
    assertThat(indexes.hasIndex(large)).isTrue();
    assertThat(indexes.hasIndex(empty)).isFalse();
    assertThat(indexes.hasIndex(one)).isTrue();
    assertThat(indexes.hasIndex(two)).isTrue();
    assertThat(indexes.hasIndex(otherTwo)).isTrue();
  }

  @Test
  void evictedListStillMergesDuplicates() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> evicted = listOf(a);
    indexes.addMessagesReplaceExistingIfMoreSevere(evicted, listOf());
    for (int i = 0; i < MessagePositionIndexes.MAX_INDEXES; i++) {
      indexes.addMessagesReplaceExistingIfMoreSevere(listOf(a, a), listOf());
    }
    assertThat(indexes.hasIndex(evicted)).isFalse();
    ValidationMessage b = message("B", "Patient.name", IssueSeverity.WARNING);
    evicted.add(b);
    ValidationMessage bError = message("B", "Patient.name", IssueSeverity.ERROR);

    indexes.addMessagesReplaceExistingIfMoreSevere(evicted, listOf(message("A", "Patient.name", IssueSeverity.WARNING), bError));

    assertSameMessages(evicted, a, bError);
  }

  @Test
  void mergedListIndexIsDropped() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.ERROR);
    List<ValidationMessage> child = listOf(a);
    indexes.addMessagesReplaceExistingIfMoreSevere(child, listOf());
    assertThat(indexes.hasIndex(child)).isTrue();

    List<ValidationMessage> parent = listOf();
    indexes.addMessagesReplaceExistingIfMoreSevere(parent, child);

    assertSameMessages(parent, a);
    assertThat(indexes.hasIndex(child)).isFalse();
    assertThat(indexes.hasIndex(parent)).isTrue();
  }

  @Test
  void returnsAddedAndReplacingMessages() {
    List<ValidationMessage> messages = listOf(message("A", "Patient.name", IssueSeverity.WARNING));
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);
    ValidationMessage b = message("B", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage information = message("A", "Patient.name", IssueSeverity.INFORMATION);

    List<ValidationMessage> taken = indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(error, b, information));

    assertSameMessages(taken, error, b);
    assertSameMessages(messages, error, b);
  }

  @Test
  void pathCommentsAreIgnored() {
    ValidationMessage withoutComment = message("A", "Bundle.entry[0].resource.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(withoutComment);
    ValidationMessage sameLocationWithComment = message("A", "Bundle.entry[0].resource/*Patient/1*/.name", IssueSeverity.WARNING);
    ValidationMessage otherEntry = message("A", "Bundle.entry[1].resource/*Patient/2*/.name", IssueSeverity.WARNING);

    // as when the same resource is validated once directly and once through a reference
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(sameLocationWithComment, otherEntry));

    assertSameMessages(messages, withoutComment, otherEntry);
  }

  @Test
  void hashCollisionFallsBackToLinearSearch() {
    // "Aa" and "BB" have the same hashCode, so only the first is in the index
    ValidationMessage aa = message("Aa", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage bb = message("BB", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(aa, bb);
    ValidationMessage bbError = message("BB", "Patient.name", IssueSeverity.ERROR);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(bbError));

    assertSameMessages(messages, aa, bbError);
  }

  @Test
  void messagesWithoutLocationNeverMatch() {
    ValidationMessage aa = message("Aa", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage bbWithoutLocation = message("BB", null, IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(aa, bbWithoutLocation);
    ValidationMessage otherWithoutLocation = message("BB", null, IssueSeverity.WARNING);
    ValidationMessage bb = message("BB", "Patient.name", IssueSeverity.WARNING);

    // bb collides with aa, so the linear search also compares it with the message without location
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(otherWithoutLocation, bb));

    assertSameMessages(messages, aa, bbWithoutLocation, otherWithoutLocation, bb);
  }
}
