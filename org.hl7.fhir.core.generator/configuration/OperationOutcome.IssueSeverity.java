      public boolean isHigherThan(IssueSeverity other) {
        return this.ordinal() < other.ordinal();
      }
