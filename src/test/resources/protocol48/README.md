`login-4.8.pb` is a FileDescriptorProto containing the four original, obfuscated
4.8 login messages and their transitive type dependencies. It is extracted from
`analysis/proto48/raw.pb`, compiled from the pinned Auscobe 4.8 archive documented
in `protocol/4.8/source-manifest.json`. Field names and numbers are not taken from
the server codec. Tests use these original descriptors as an independent client
decoder. The original archive is credited to Hiro420 / CockRooms / KazusaLoader.

`openstate-4.8.pb` contains the original `DDBAKABBLOI` and `DFLJNLJIFEM`
messages, including their nested map entries, extracted from the same `raw.pb`.
The native handler for `DDBAKABBLOI` shares the `SetOpenStateRsp` update path;
the handler for `DFLJNLJIFEM` resets the state store before applying its map.

`map-area-4.8.pb` contains the original area query, reply, unlock notification
and city descriptors from the same archive. `map-area-reference-3.bin` is an
existing scene 3 reply (CMD 22550) from the user's successful reference session;
it contains area IDs and city data, with no login credentials. Tests compare
the area list layout without importing reference progress into player saves.

`inventory-snapshot-v58-4.8.pb` archives the original `AOKOEMCABCH`
(PlayerStoreNotify), `FOGIHHJKLCM` (StoreItemChangeNotify), Item and their
transitive dependencies from the same `raw.pb`. The large inventory regression
uses this independent decoder and the shipped KCP implementation to check the
login snapshot and its continuation packets without changing saved quantities.

`arlecchino-clear-v69-4.8.pb` contains the original 4.8 skill-success, combat,
avatar fight-property and server global-value notification descriptors from the
same archive. The global-value notification includes its original uint32 tag 6,
which carries the ability-variable hash separately from entity ID and value.

`all-native-v78.pb` freezes every original native message from the same `raw.pb`;
`all-model-v78.pb` contains the descriptors exported from the actual compiled
server Java classes. `bridge-all-v78.json` contains independent native/model
field vectors, including nonzero, negative, high-bit, packed collection, map,
and message values. It covers every bridge field except the explicitly listed
native codecs, which have their own feature tests. Fifteen private model fields
intentionally use `UnknownFieldSet`; their source declarations are recorded in
`protocol/4.8/cmdid-v78-private-model-fields.json`. Nested field semantics and
message identities are supported by separately recorded evidence, not proven by
wire compatibility alone. These tests do not simulate all gameplay systems.
