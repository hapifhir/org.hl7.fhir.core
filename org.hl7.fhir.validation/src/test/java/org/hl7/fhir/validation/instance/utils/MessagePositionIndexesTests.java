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

  @Test
  void newMessagesAreAdded() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.ERROR);
    List<ValidationMessage> messages = listOf(a);
    ValidationMessage otherText = message("B", "Patient.name", IssueSeverity.ERROR);
    ValidationMessage otherLocation = message("A", "Patient.gender", IssueSeverity.ERROR);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(otherText, otherLocation));

    assertThat(messages).containsExactly(a, otherText, otherLocation);
  }

  @Test
  void moreSevereMessageReplacesFirstMatch() {
    ValidationMessage first = message("A", "Patient.name", IssueSeverity.WARNING);
    ValidationMessage second = message("A", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = listOf(first, second);
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(error));

    assertThat(messages).containsExactly(error, second);
  }

  @Test
  void lessSevereMessageIsDropped() {
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);
    List<ValidationMessage> messages = listOf(error);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(message("A", "Patient.name", IssueSeverity.WARNING)));

    assertThat(messages).containsExactly(error);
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

    assertThat(messages).containsExactly(error);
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

    assertThat(messages).containsExactly(a, b, d, e);
  }

  @Test
  void fullSizeLimitedListStillMergesDuplicates() {
    ValidationMessage a = message("A", "Patient.name", IssueSeverity.WARNING);
    List<ValidationMessage> messages = new BoundedSizeList<>(listOf(a), 2);
    ValidationMessage error = message("A", "Patient.name", IssueSeverity.ERROR);
    ValidationMessage b = message("B", "Patient.name", IssueSeverity.WARNING);

    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(error, b));
    assertThat(messages).containsExactly(error, b);

    // the list is full: a more severe duplicate still replaces, a new message exceeds the limit
    ValidationMessage bError = message("B", "Patient.name", IssueSeverity.ERROR);
    indexes.addMessagesReplaceExistingIfMoreSevere(messages, listOf(bError));
    assertThat(messages).containsExactly(error, bError);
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
  void mergedListIndexIsDropped() {
    List<ValidationMessage> child = listOf(message("A", "Patient.name", IssueSeverity.ERROR));
    indexes.addMessagesReplaceExistingIfMoreSevere(child, listOf());
    assertThat(indexes.hasIndex(child)).isTrue();

    List<ValidationMessage> parent = listOf();
    indexes.addMessagesReplaceExistingIfMoreSevere(parent, child);

    assertThat(parent).containsExactlyElementsOf(child);
    assertThat(indexes.hasIndex(child)).isFalse();
    assertThat(indexes.hasIndex(parent)).isTrue();
  }
}
