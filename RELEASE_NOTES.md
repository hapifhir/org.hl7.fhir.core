## Validator Changes

* no changes

## Other code changes

* FHIRPath: decimal division (`/`) no longer rounds the quotient to the precision of the least precise operand (`12.0 / 11.9644` gave `1.00`, `1 / 3` gave `0.3`) (#2930)
