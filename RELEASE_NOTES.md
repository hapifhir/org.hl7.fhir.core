## Validator Changes

* no changes

## Other code changes

* Rendering: narratives from Liquid templates use the unique local prefix (set for each language after the first in a multi-language IG) on their `id`s, `a` names, `headers` and local `#` links, as the other renderers do, so the narratives no longer repeat anchors (#2927). A local `#` link in a template that points to an anchor outside the narrative is prefixed too, so in those languages it no longer finds its target
