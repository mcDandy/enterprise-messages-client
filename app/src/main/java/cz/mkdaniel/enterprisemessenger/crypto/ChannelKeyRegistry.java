package cz.mkdaniel.enterprisemessenger.crypto;

import android.util.Log;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The AES key of every channel this device has ever opened, sealed in the Android KeyStore.
 * <p>
 * A channel key used to be {@code SHA-256("ems-channel-" + channelId)}: public, recomputable by
 * anyone who knows the (sequential, server-supplied) channel id, and therefore no encryption at all
 * for anyone but its author. Here a channel key is 32 random bytes, generated once per channel and
 * never derived from anything the server could know. Members learn it from a peer through the
 * existing ECDH unicast path ({@code TYPE_UNICAST_ROTATED_KEY}), and the server only ever sees
 * ciphertext.
 * <p>
 * Stored value per channel is {@code [16-byte version UUID][32-byte key]} under
 * {@code channel_<id>}, plus a bounded history under {@code channel_<id>_hist} so messages written
 * before a rotation stay readable.
 */
public class ChannelKeyRegistry {

    /**
     * Sink key prefix of the current channel keys, e.g. {@code channel_42}.
     */
    public static final String KEY_PREFIX = "channel_";
    /**
     * Suffix of the per-channel readable-key history, e.g. {@code channel_42_hist}.
     */
    public static final String HISTORY_SUFFIX = "_hist";
    /**
     * Suffix of the per-channel map from the server's key-row versions to the key versions this
     * device actually holds, e.g. {@code channel_42_srv}. Shares {@link #KEY_PREFIX} so a wipe of the
     * prefix takes the map with it.
     */
    public static final String SERVER_MAP_SUFFIX = "_srv";
    /**
     * How many superseded keys per channel stay readable. Every membership change re-keys the
     * channel, so this is the number of joins and leaves a member can go through and still read the
     * whole history; 256 covers years of them.
     * <p>
     * The bound is not free: the sealed blob reaches {@code 256 * 48 = 12 KiB} per channel, and a
     * payload this device holds no key for makes the reader walk every candidate once before giving
     * up. A message the device can actually read stops at the first or second candidate, so only
     * foreign or corrupted payloads pay for the full list.
     */
    static final int MAX_HISTORY = 256;
    private static final String TAG = "ChannelKeyRegistry";
    private static final int KEY_LENGTH_BYTES = 32;
    private static final int UUID_LENGTH_BYTES = 16;
    /**
     * One entry of the server-version map: the server's key-row uuid followed by this device's key
     * version for the same rotation.
     */
    private static final int MAP_ENTRY_LENGTH = 2 * UUID_LENGTH_BYTES;

    private final SecureBlobStore blobs;
    private final SecureRandom random = new SecureRandom();
    /**
     * Counts every change of this device's key material: a key created, rotated, adopted or
     * forgotten. Whether a payload can be opened depends on nothing else, so a caller may cache the
     * verdict of a failed attempt and only has to retry it once this counter moves.
     */
    private long keyEpoch = 0L;

    /**
     * The value {@link #keyEpoch} held the last time {@code channelId} gained or lost a key, so a
     * reader can tell whether the keys of <i>that</i> channel have moved since it gave up on a
     * payload. Bounded by the number of channels this device holds a key for.
     */
    private final Map<Long, Long> channelKeyEpoch = new HashMap<>();

    public ChannelKeyRegistry(SecureBlobStore blobs) {
        this.blobs = blobs;
    }

    /**
     * Decodes a key version and key from their packed byte representation.
     *
     * @param source the source byte array
     * @param offset the byte offset at which to read or write
     * @return the to key version result
     */
    private static KeyVersion toKeyVersion(byte[] source, int offset) {
        final long mostSignificant = readLong(source, offset);
        final long leastSignificant = readLong(source, offset + Long.BYTES);

        final byte[] key = new byte[KEY_LENGTH_BYTES];
        System.arraycopy(source, offset + UUID_LENGTH_BYTES, key, 0, KEY_LENGTH_BYTES);

        return new KeyVersion(new UUID(mostSignificant, leastSignificant), key);
    }

    /**
     * Writes the UUID.
     *
     * @param uuid the key-version UUID
     * @param target the destination byte array
     * @param offset the byte offset at which to read or write
     */
    private static void writeUuid(UUID uuid, byte[] target, int offset) {
        writeLong(uuid.getMostSignificantBits(), target, offset);
        writeLong(uuid.getLeastSignificantBits(), target, offset + Long.BYTES);
    }

    /**
     * Writes the long.
     *
     * @param value the value to process
     * @param target the destination byte array
     * @param offset the byte offset at which to read or write
     */
    private static void writeLong(long value, byte[] target, int offset) {
        for (int i = 0; i < Long.BYTES; ++i) {
            target[offset + i] = (byte) (value >>> (8 * (Long.BYTES - 1 - i)));
        }
    }

    /**
     * Reads the long.
     *
     * @param source the source byte array
     * @param offset the byte offset at which to read or write
     * @return the read long result
     */
    private static long readLong(byte[] source, int offset) {
        long value = 0;

        for (int i = 0; i < Long.BYTES; ++i) {
            value = (value << 8) | (source[offset + i] & 0xFFL);
        }

        return value;
    }

    /**
     * Parses the channel identifier.
     *
     * @param alias the stored key alias
     * @return the parse channel identifier result
     */
    private static long parseChannelId(String alias) {
        try {
            return Long.parseLong(alias.substring(KEY_PREFIX.length()).replace(HISTORY_SUFFIX, ""));
        } catch (NumberFormatException malformed) {
            return -1L;
        }
    }

    /**
     * Builds the storage alias for a channel current key.
     *
     * @param channelId the identifier of the channel
     * @return the current alias result
     */
    private static String currentAlias(long channelId) {
        return KEY_PREFIX + channelId;
    }

    /**
     * Builds the storage alias for a channel key history.
     *
     * @param channelId the identifier of the channel
     * @return the history alias result
     */
    private static String historyAlias(long channelId) {
        return KEY_PREFIX + channelId + HISTORY_SUFFIX;
    }

    /**
     * Builds the storage alias for the server-to-client key version map.
     *
     * @param channelId the identifier of the channel
     * @return the server map alias result
     */
    private static String serverMapAlias(long channelId) {
        return KEY_PREFIX + channelId + SERVER_MAP_SUFFIX;
    }

    /**
     * Reads the UUID.
     *
     * @param source the source byte array
     * @param offset the byte offset at which to read or write
     * @return the read UUID result
     */
    private static UUID readUuid(byte[] source, int offset) {
        return new UUID(readLong(source, offset), readLong(source, offset + Long.BYTES));
    }

    /**
     * Returns whether UUID at.
     *
     * @param source the source byte array
     * @param offset the byte offset at which to read or write
     * @param uuid the key-version UUID
     * @return UUID at.
     */
    private static boolean isUuidAt(byte[] source, int offset, UUID uuid) {
        return readLong(source, offset) == uuid.getMostSignificantBits()
                && readLong(source, offset + Long.BYTES) == uuid.getLeastSignificantBits();
    }

    /**
     * Returns this device's key for {@code channelId}, creating a random one on first use.
     * Idempotent: two calls in a row hand out the same key and report
     * {@code freshlyCreated == false} the second time, so opening a channel repeatedly does not
     * re-key it.
     *
     * @throws KeyStoreUnavailableException when the sealing key is unusable and no key can be
     *                                      stored; without persistence the key would be lost on
     *                                      the next restart, so this is a hard failure
     *
     * @param channelId the identifier of the channel
     * @return the ensure channel key result
     */
    public synchronized GenerationResult ensureChannelKey(long channelId) throws KeyStoreUnavailableException {
        final KeyVersion existing = currentKeyVersion(channelId);
        if (existing != null) {
            return new GenerationResult(existing, false);
        }

        final byte[] key = new byte[KEY_LENGTH_BYTES];
        random.nextBytes(key);

        final GenerationResult created = new GenerationResult(new KeyVersion(UUID.randomUUID(), key), true);

        persist(channelId, created.version(), created.key());

        Log.d(TAG, "Generated a channel key for channel " + channelId);

        return created;
    }

    /**
     * Replaces the channel's key with a fresh random one, in response to the server asking this
     * device to re-key the channel ({@code TYPE_KEY_ROTATION}). The superseded key moves into the
     * history, so messages already sent with it stay readable.
     *
     * @param channelId the identifier of the channel
     * @return the rotate channel key result
     * @throws KeyStoreUnavailableException if the secure key store cannot provide the required key.
     */
    public synchronized GenerationResult rotateChannelKey(long channelId) throws KeyStoreUnavailableException {
        final byte[] key = new byte[KEY_LENGTH_BYTES];
        random.nextBytes(key);

        final GenerationResult created =
                new GenerationResult(new KeyVersion(UUID.randomUUID(), key), true);

        final KeyVersion previous = currentKeyVersion(channelId);
        if (previous != null) {
            appendHistory(channelId, previous);
        }

        persist(channelId, created.version(), created.key());

        Log.d(TAG, "Rotated the key of channel " + channelId);

        return created;
    }

    /**
     * A fresh random key and version that are deliberately <b>not</b> stored. The caller seals them
     * for the other members and only calls {@link #adoptChannelKey} once the server accepted the
     * membership change that carries them. Rotating before that answer used to leave this device
     * holding a key nobody else had, and a failed request then made the channel unreadable for good.
     *
     * @return the new unstored key result
     */
    public KeyVersion newUnstoredKey() {
        final byte[] key = new byte[KEY_LENGTH_BYTES];
        random.nextBytes(key);

        return new KeyVersion(UUID.randomUUID(), key);
    }

    /**
     * Adopts a key received from another member, superseding whatever this device had. The old key
     * is moved into the history so older messages stay readable.
     *
     * @return {@code false} when {@code key} is not a usable channel key or is already the current
     * one (nothing to do, and no reason to re-distribute it)
     */
    public synchronized boolean adoptChannelKey(long channelId, UUID version, byte[] key)
            throws KeyStoreUnavailableException {
        if (version == null || key == null || key.length != KEY_LENGTH_BYTES) {
            Log.w(TAG, "Rejected a channel key for channel " + channelId + " with a wrong shape");

            return false;
        }

        final KeyVersion existing = currentKeyVersion(channelId);
        if (existing != null
                && existing.version().equals(version)
                && Arrays.equals(existing.key(), key)) {
            return false;
        }

        // A key this device already superseded is by definition older than the one it holds now, and
        // the versions are random uuids that carry no order of their own. Making an old one current
        // again would bury the newer key in the history and leave every message written with it
        // unopenable, which is what happens when the server replays an envelope that was queued
        // before a newer rotation had already been adopted.
        if (existing != null && isSuperseded(channelId, version)) {
            Log.w(TAG, "Ignored key " + version + " of channel " + channelId
                    + ": this device already superseded it and adopting it would downgrade the channel");

            return false;
        }

        if (existing != null && !existing.version().equals(version)) {
            appendHistory(channelId, existing);
        }

        persist(channelId, version, key);

        Log.d(TAG, "Adopted channel key " + version + " for channel " + channelId);

        return true;
    }

    /**
     * Current key of the channel, or {@code null} when this device has never opened it.
     *
     * @param channelId the identifier of the channel
     * @return the current key data
     */
    public synchronized byte[] currentKey(long channelId) {
        final KeyVersion current = currentKeyVersion(channelId);

        return current == null ? null : current.key();
    }

    /**
     * Version of {@link #currentKey(long)}, or {@code null} when the channel has no key.
     *
     * @param channelId the identifier of the channel
     * @return the current version result
     */
    public synchronized UUID currentVersion(long channelId) {
        final KeyVersion current = currentKeyVersion(channelId);

        return current == null ? null : current.version();
    }

    /**
     * Every key that could open a message of {@code channelId}: the current one first, then the
     * superseded ones newest first. A wrong candidate only fails its GCM tag check, so trying them
     * in order is safe.
     *
     * @param channelId the identifier of the channel
     * @return the decrypt candidates collection
     */
    public synchronized List<KeyVersion> decryptCandidates(long channelId) {
        final List<KeyVersion> candidates = new ArrayList<>();

        final KeyVersion current = currentKeyVersion(channelId);
        if (current != null) {
            candidates.add(current);
        }

        candidates.addAll(readHistory(channelId));

        return candidates;
    }

    /**
     * Value of the key-material change counter. Reading it before and after a decryption attempt
     * tells a caller whether the keys that failed are still the keys on this device, which is what
     * lets a reader cache an unreadable message without losing it for good.
     *
     * <p>
     * Prefer {@link #keyEpoch(long)} when the attempt concerns one channel: this counter is global,
     * so a rotation in any other channel moves it too and throws away verdicts that are still true.
     *
     * @return the key epoch result
     */
    public synchronized long keyEpoch() {
        return keyEpoch;
    }

    /**
     * Value of {@link #keyEpoch()} as it stood when {@code channelId} last gained or lost a key.
     * A verdict about a payload of that channel stays valid until this value moves, which is a much
     * narrower condition than the global counter: traffic in another channel must not make a reader
     * re-sweep keys it has already tried.
     *
     * @param channelId the identifier of the channel
     * @return the per-channel key epoch result
     */
    public synchronized long keyEpoch(long channelId) {
        final Long touched = channelKeyEpoch.get(channelId);

        return touched == null ? keyEpoch : touched;
    }

    /**
     * Makes a key readable on {@code channelId} without making it the current one.
     * <p>
     * For keys recovered from another member: history written under them has to open, while new
     * messages must keep going out under the key the whole channel shares now. Making a recovered key
     * current would send this device back to an older key, which is exactly what
     * {@link #adoptChannelKey} refuses to do.
     *
     * @return {@code false} when this device already knows the key or it is malformed
     */
    public synchronized boolean addReadableKey(long channelId, UUID version, byte[] key)
            throws KeyStoreUnavailableException {
        if (version == null || key == null || key.length != KEY_LENGTH_BYTES) {
            return false;
        }

        final KeyVersion current = currentKeyVersion(channelId);
        if ((current != null && current.version().equals(version)) || isSuperseded(channelId, version)) {
            return false;
        }

        appendHistory(channelId, new KeyVersion(version, key));

        // A key this device can now open has to invalidate any cached "nothing opens that payload".
        markKeyEpoch(channelId);

        Log.d(TAG, "Added recovered key " + version + " of channel " + channelId + " as readable only");

        return true;
    }

    /**
     * Records that the server's key row {@code serverVersion} of {@code channelId} is the same
     * rotation as the key version {@code clientVersion} this device holds.
     * <p>
     * The two are unrelated namespaces: the server mints its own uuid per rotation and the client's
     * real version travels only inside the sealed envelope, so a message's {@code keyVersion} is
     * otherwise useless and every history payload has to be tried against every key the channel has
     * ever had. Both halves arrive together in one {@code TYPE_UNICAST_ROTATED_KEY} - the server's uuid
     * in the header, the client's inside the envelope - which is the only moment the pairing can be
     * learned, and the header is otherwise discarded.
     *
     * @param channelId the identifier of the channel
     * @param serverVersion the server-side key version
     * @param clientVersion the client-side version associated with the server version
     * @throws KeyStoreUnavailableException if the secure key store cannot provide the required key.
     */
    public synchronized void rememberServerVersion(long channelId, UUID serverVersion,
                                                   UUID clientVersion) throws KeyStoreUnavailableException {
        if (serverVersion == null || clientVersion == null) {
            return;
        }

        final byte[] stored = blobs.load(serverMapAlias(channelId));
        final List<byte[]> pairs = new ArrayList<>();

        if (stored != null && stored.length % MAP_ENTRY_LENGTH == 0) {
            for (int offset = 0; offset + MAP_ENTRY_LENGTH <= stored.length; offset += MAP_ENTRY_LENGTH) {
                if (isUuidAt(stored, offset, serverVersion)) {
                    continue;
                }

                final byte[] pair = new byte[MAP_ENTRY_LENGTH];
                System.arraycopy(stored, offset, pair, 0, MAP_ENTRY_LENGTH);
                pairs.add(pair);
            }
        }

        final byte[] fresh = new byte[MAP_ENTRY_LENGTH];
        writeUuid(serverVersion, fresh, 0);
        writeUuid(clientVersion, fresh, UUID_LENGTH_BYTES);
        pairs.add(fresh);

        while (pairs.size() > MAX_HISTORY) {
            pairs.remove(0);
        }

        final byte[] packed = new byte[pairs.size() * MAP_ENTRY_LENGTH];
        for (int i = 0; i < pairs.size(); ++i) {
            System.arraycopy(pairs.get(i), 0, packed, i * MAP_ENTRY_LENGTH, MAP_ENTRY_LENGTH);
        }

        blobs.put(serverMapAlias(channelId), packed);
    }

    /**
     * @return the key version this device holds for the server's key row {@code serverVersion}, or
     * {@code null} when this device never took part in that rotation - which is precisely the case of
     * a payload it cannot read, and the only way to name the key it is missing
     *
     * @param channelId the identifier of the channel
     * @param serverVersion the server-side key version
     */
    public synchronized UUID clientVersionFor(long channelId, UUID serverVersion) {
        if (serverVersion == null) {
            return null;
        }

        final byte[] stored = blobs.load(serverMapAlias(channelId));
        if (stored == null || stored.length % MAP_ENTRY_LENGTH != 0) {
            return null;
        }

        for (int offset = 0; offset + MAP_ENTRY_LENGTH <= stored.length; offset += MAP_ENTRY_LENGTH) {
            if (isUuidAt(stored, offset, serverVersion)) {
                return readUuid(stored, offset + UUID_LENGTH_BYTES);
            }
        }

        return null;
    }

    /**
     * Forgets a channel's key, its history and its server-version map, e.g. after the channel was
     * deleted.
     *
     * @param channelId the identifier of the channel
     */
    public synchronized void forget(long channelId) {
        blobs.remove(currentAlias(channelId));
        blobs.remove(historyAlias(channelId));
        blobs.remove(serverMapAlias(channelId));

        markKeyEpoch(channelId);
    }

    /**
     * Forgets all keys with KEY_PREFIX, and clears channelKeyEpoch.
     */
    public synchronized void forgetAll() {
        for (final String key : blobs.keysWithPrefix(KEY_PREFIX)) {
            blobs.remove(key);
        }

        ++keyEpoch;

        // No channel keeps a key any more, so every per-channel stamp would name keys that are gone.
        channelKeyEpoch.clear();
    }

    /**
     * Every channel key this device holds, flattened for a backup archive. Entries whose sealed
     * blob cannot be opened (a master key that no longer exists) are skipped, which is what makes
     * an export of a partially damaged store still useful.
     *
     * @return the exportable entries collection
     */
    public synchronized List<ChannelKeyEntry> exportableEntries() {
        final List<ChannelKeyEntry> entries = new ArrayList<>();

        for (final String alias : blobs.keysWithPrefix(KEY_PREFIX)) {
            if (alias.endsWith(HISTORY_SUFFIX)) {
                continue;
            }

            final long channelId = parseChannelId(alias);
            if (channelId < 0) {
                continue;
            }

            final List<KeyVersion> versions = decryptCandidates(channelId);
            if (versions.isEmpty()) {
                continue;
            }

            entries.add(new ChannelKeyEntry(channelId, versions));
        }

        return entries;
    }

    /**
     * Re-inserts backup entries into this device's store. Oldest versions are adopted first so the
     * newest one ends up current, and each adoption pushes the previous one into the history.
     *
     * @return how many channels received at least one key
     *
     * @param entries the key entries to import
     * @throws KeyStoreUnavailableException if the secure key store cannot provide the required key.
     */
    public synchronized int importEntries(List<ChannelKeyEntry> entries) throws KeyStoreUnavailableException {
        if (entries == null || entries.isEmpty()) {
            return 0;
        }

        int imported = 0;

        for (final ChannelKeyEntry entry : entries) {
            final List<KeyVersion> versions = entry.versions();
            if (versions.isEmpty()) {
                continue;
            }

            // decryptCandidates() is newest-first; adopting oldest-first leaves the newest current.
            for (int i = versions.size() - 1; i >= 0; --i) {
                final KeyVersion version = versions.get(i);
                adoptChannelKey(entry.channelId(), version.version(), version.key());
            }

            ++imported;
        }

        return imported;
    }

    /**
     * Whether {@code version} is one of the keys this device already replaced on {@code channelId}.
     * Such a key stays readable through {@link #decryptCandidates(long)} but must never become the
     * current one again, because the version uuids are random and carry no ordering that could
     * otherwise tell a replayed envelope from a newer rotation.
     *
     * @param channelId the identifier of the channel
     * @param version the key version
     * @return superseded.
     */
    private boolean isSuperseded(long channelId, UUID version) {
        for (final KeyVersion superseded : readHistory(channelId)) {
            if (superseded.version().equals(version)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Loads the current version and key for the channel.
     *
     * @param channelId the identifier of the channel
     * @return the current key version result
     */
    private KeyVersion currentKeyVersion(long channelId) {
        final byte[] stored = blobs.load(currentAlias(channelId));
        if (stored == null || stored.length != UUID_LENGTH_BYTES + KEY_LENGTH_BYTES) {
            return null;
        }

        return toKeyVersion(stored, 0);
    }

    /**
     * Persists a channel key and its version in secure storage.
     *
     * @param channelId the identifier of the channel
     * @param version the key version
     * @param key the encryption key to use
     * @throws KeyStoreUnavailableException if the secure key store cannot provide the required key.
     */
    private void persist(long channelId, UUID version, byte[] key) throws KeyStoreUnavailableException {
        final byte[] stored = new byte[UUID_LENGTH_BYTES + KEY_LENGTH_BYTES];

        writeUuid(version, stored, 0);
        System.arraycopy(key, 0, stored, UUID_LENGTH_BYTES, KEY_LENGTH_BYTES);

        blobs.put(currentAlias(channelId), stored);

        // Every key this device starts holding - created, rotated or adopted from a peer - goes
        // through here, so the counter cannot miss a change that could open a new payload.
        markKeyEpoch(channelId);
    }

    /**
     * Records that the keys of {@code channelId} changed, bumping the global counter and stamping
     * the channel with the new value.
     */
    private void markKeyEpoch(long channelId) {
        ++keyEpoch;
        channelKeyEpoch.put(channelId, keyEpoch);
    }

    /**
     * Appends the history.
     *
     * @param channelId the identifier of the channel
     * @param superseded the previous channel key being archived
     * @throws KeyStoreUnavailableException if the secure key store cannot provide the required key.
     */
    private void appendHistory(long channelId, KeyVersion superseded) throws KeyStoreUnavailableException {
        final List<KeyVersion> history = readHistory(channelId);

        history.add(0, superseded);

        while (history.size() > MAX_HISTORY) {
            history.remove(history.size() - 1);
        }

        final byte[] packed = new byte[history.size() * (UUID_LENGTH_BYTES + KEY_LENGTH_BYTES)];

        for (int i = 0; i < history.size(); ++i) {
            final KeyVersion version = history.get(i);
            final int offset = i * (UUID_LENGTH_BYTES + KEY_LENGTH_BYTES);

            writeUuid(version.version(), packed, offset);
            System.arraycopy(version.key(), 0, packed, offset + UUID_LENGTH_BYTES, KEY_LENGTH_BYTES);
        }

        blobs.put(historyAlias(channelId), packed);
    }

    /**
     * Reads the history.
     *
     * @param channelId the identifier of the channel
     * @return the read history collection
     */
    private List<KeyVersion> readHistory(long channelId) {
        final List<KeyVersion> history = new ArrayList<>();

        final byte[] packed = blobs.load(historyAlias(channelId));
        if (packed == null || packed.length == 0) {
            return history;
        }

        final int entryLength = UUID_LENGTH_BYTES + KEY_LENGTH_BYTES;
        if (packed.length % entryLength != 0) {
            Log.w(TAG, "History of channel " + channelId + " has a torn entry, ignoring it");

            return history;
        }

        for (int offset = 0; offset + entryLength <= packed.length; offset += entryLength) {
            history.add(toKeyVersion(packed, offset));
        }

        return history;
    }

    /**
     * A key plus the version it is known by.
     */
    public static final class KeyVersion {
        private final UUID version;
        private final byte[] key;

        public KeyVersion(UUID version, byte[] key) {
            this.version = version;
            this.key = key;
        }

        /**
         * Returns the key version UUID.
         *
         * @return the key version UUID
         */
        public UUID version() {
            return version;
        }

        /**
         * Returns the key bytes.
         *
         * @return the key bytes
         */
        public byte[] key() {
            return key;
        }
    }

    /**
     * Outcome of {@link #ensureChannelKey(long)}: the key to use and whether this device just
     * invented it, which is exactly when it has to be distributed to the other members.
     */
    public static final class GenerationResult {
        private final KeyVersion keyVersion;
        private final boolean freshlyCreated;

        GenerationResult(KeyVersion keyVersion, boolean freshlyCreated) {
            this.keyVersion = keyVersion;
            this.freshlyCreated = freshlyCreated;
        }

        /**
         * Returns the key bytes.
         *
         * @return the key bytes
         */
        public byte[] key() {
            return keyVersion.key();
        }

        /**
         * Returns the key version UUID.
         *
         * @return the key version UUID
         */
        public UUID version() {
            return keyVersion.version();
        }

        /**
         * Returns whether the channel key was freshly generated.
         *
         * @return {@code true} if this result represents a newly generated channel key
         */
        public boolean freshlyCreated() {
            return freshlyCreated;
        }
    }

    /**
     * One channel's keys as they travel through a backup archive.
     */
    public static final class ChannelKeyEntry {
        private final long channelId;
        private final List<KeyVersion> versions;

        public ChannelKeyEntry(long channelId, List<KeyVersion> versions) {
            this.channelId = channelId;
            this.versions = new ArrayList<>(versions);
        }

        /**
         * Returns the channel identifier.
         *
         * @return the channel identifier
         */
        public long channelId() {
            return channelId;
        }

        /**
         * Current version first, then superseded ones newest first.
         *
         * @return the versions collection
         */
        public List<KeyVersion> versions() {
            return new ArrayList<>(versions);
        }

        /**
         * Appends a superseded version, used while reading a backup archive.
         *
         * @param version the key version
         */
        void addVersion(KeyVersion version) {
            versions.add(version);
        }
    }
}
