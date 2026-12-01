package org.hl7.fhir.validation.instance.utils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import org.hl7.fhir.utilities.validation.ValidationMessage;

/**
 * Merges validation messages into a message list without searching the whole list for each new message.
 *
 * It keeps a {@link MessagePositionIndex} for each list that is merged into. Only a few are kept, so that the
 * temporary lists (per slice, per profile) are not retained for the whole validation run.
 */
public class MessagePositionIndexes {

  static final int MAX_INDEXES = 4;

  // identity keys: a list's hashCode changes as it grows
  private final Map<List<ValidationMessage>, MessagePositionIndex> indexByList = new IdentityHashMap<>();

  /**
   * Adds each new message to messages, unless messages already has one with the same message and stripped location.
   * In that case the existing message is replaced if the new one is more severe.
   *
   * @return the new messages that were added or replaced an existing one
   */
  public List<ValidationMessage> addMessagesReplaceExistingIfMoreSevere(List<ValidationMessage> messages, List<ValidationMessage> newMessages) {
    // newMessages is finished and never merged into again, so its index must not take a slot
    indexByList.remove(newMessages);
    MessagePositionIndex positionIndex = indexFor(messages);
    List<ValidationMessage> takenMessages = new ArrayList<>();
    for (ValidationMessage newMessage : newMessages) {
      if (addMessageReplaceExistingIfMoreSevere(messages, positionIndex, newMessage)) {
        takenMessages.add(newMessage);
      }
    }
    return takenMessages;
  }

  boolean hasIndex(List<ValidationMessage> messages) {
    return indexByList.containsKey(messages);
  }

  // true if newMessage was added or replaced an existing message
  private static boolean addMessageReplaceExistingIfMoreSevere(List<ValidationMessage> messages, MessagePositionIndex positionIndex, ValidationMessage newMessage) {
    Integer existingPosition = positionIndex.findPosition(messages, newMessage);
    if (existingPosition == null) {
      messages.add(newMessage);
      return true;
    }
    if (isMoreSevere(newMessage, messages.get(existingPosition))) {
      positionIndex.replace(messages, existingPosition, newMessage);
      return true;
    }
    return false;
  }

  private MessagePositionIndex indexFor(List<ValidationMessage> messages) {
    MessagePositionIndex positionIndex = indexByList.computeIfAbsent(messages, key -> new MessagePositionIndex());
    if (indexByList.size() > MAX_INDEXES) {
      removeSmallestList();
    }
    return positionIndex;
  }

  // drop the smallest list, not the least recent: the list merged into once per entry/profile receives every entry's messages so it is the largest,
  // while 8-11 other lists can be touched between two of its merges
  private void removeSmallestList() {
    indexByList.keySet().stream()
      .min(Comparator.comparingInt(List::size))
      .ifPresent(indexByList::remove);
  }

  private static boolean isMoreSevere(ValidationMessage message, ValidationMessage other) {
    return message.getLevel().ordinal() < other.getLevel().ordinal();
  }
}
