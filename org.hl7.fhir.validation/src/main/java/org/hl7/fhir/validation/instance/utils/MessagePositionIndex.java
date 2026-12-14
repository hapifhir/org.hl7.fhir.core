package org.hl7.fhir.validation.instance.utils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.hl7.fhir.utilities.validation.ValidationMessage;

/**
 * Remembers, for one message list, the position of the first message for each (message, stripped location).
 *
 * It is kept across merges because the same growing list is merged into once per resource/profile, so each call
 * only indexes the messages added since the previous one.
 */
class MessagePositionIndex {

  private final Map<Integer, Integer> positionByKeyHash = new HashMap<>();
  private int indexedMessageCount = 0;
  private ValidationMessage lastIndexedMessage;

  /**
   * @return the position of the first message in messages with the same message and stripped location, or null
   */
  Integer findPosition(List<ValidationMessage> messages, ValidationMessage message) {
    catchUpWith(messages);
    if (!isIndexable(message)) {
      return null;
    }
    Integer position = positionByKeyHash.get(keyHash(message));
    if (position == null || matches(message, messages.get(position))) {
      return position;
    }
    // hash collision, or a message that was changed in place after it was indexed
    return linearSearch(messages, message);
  }

  void replace(List<ValidationMessage> messages, int position, ValidationMessage message) {
    messages.set(position, message);
    if (position == indexedMessageCount - 1) {
      lastIndexedMessage = message;
    }
  }

  private void catchUpWith(List<ValidationMessage> messages) {
    if (isStale(messages)) {
      positionByKeyHash.clear();
      indexedMessageCount = 0;
    }
    indexNewMessages(messages);
  }

  // the list has shrunk, or messages were removed and others added since the last call
  private boolean isStale(List<ValidationMessage> messages) {
    if (indexedMessageCount == 0) {
      return false;
    }
    return messages.size() < indexedMessageCount || messages.get(indexedMessageCount - 1) != lastIndexedMessage;
  }

  private void indexNewMessages(List<ValidationMessage> messages) {
    for (; indexedMessageCount < messages.size(); indexedMessageCount++) {
      ValidationMessage message = messages.get(indexedMessageCount);
      if (isIndexable(message)) {
        positionByKeyHash.putIfAbsent(keyHash(message), indexedMessageCount);
      }
    }
    lastIndexedMessage = indexedMessageCount == 0 ? null : messages.get(indexedMessageCount - 1);
  }

  private static Integer linearSearch(List<ValidationMessage> messages, ValidationMessage message) {
    for (int i = 0; i < messages.size(); i++) {
      if (matches(message, messages.get(i))) {
        return i;
      }
    }
    return null;
  }

  // message must be indexable; other may be any message in the list
  private static boolean matches(ValidationMessage message, ValidationMessage other) {
    return isIndexable(other) && message.getMessage().equals(other.getMessage()) && message.getStrippedLocation().equals(other.getStrippedLocation());
  }

  // messages without message text or location never match
  private static boolean isIndexable(ValidationMessage message) {
    return message.getMessage() != null && message.getLocation() != null;
  }

  private static int keyHash(ValidationMessage message) {
    return 31 * message.getMessage().hashCode() + message.getStrippedLocation().hashCode();
  }
}
