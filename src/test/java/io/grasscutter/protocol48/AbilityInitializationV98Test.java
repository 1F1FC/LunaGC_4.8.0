package io.grasscutter.protocol48;

import static io.grasscutter.protocol48.NativeProtocolFixture.*;
import static org.junit.jupiter.api.Assertions.*;

import com.google.protobuf.Message;
import emu.grasscutter.net.proto.AbilityAppliedAbilityOuterClass.AbilityAppliedAbility;
import emu.grasscutter.net.proto.AbilityStringOuterClass.AbilityString;
import emu.grasscutter.net.proto.AbilitySyncStateInfoOuterClass.AbilitySyncStateInfo;
import emu.grasscutter.net.proto.AvatarEnterSceneInfoOuterClass.AvatarEnterSceneInfo;
import emu.grasscutter.net.proto.PlayerEnterSceneInfoNotifyOuterClass.PlayerEnterSceneInfoNotify;
import emu.grasscutter.net.proto.RegionInfoOuterClass.RegionInfo;
import emu.grasscutter.net.proto48.LoginMessages;
import emu.grasscutter.net.proto48.Protocol48;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AbilityInitializationV98Test {
    private static final String FIXTURE = "ability-initialization-v98-4.8.pb";

    @Test
    void loginEnablesNativeAbilityStringHashConsumption() throws Exception {
        var actual =
                parse(FIXTURE, "OHMIGHGDCFA", LoginMessages.loginResponse(RegionInfo.getDefaultInstance()));
        var hashMode = actual.getDescriptorForType().findFieldByName("EAEHGKPBMIN");
        assertEquals(5, hashMode.getNumber());
        assertEquals(true, actual.getField(hashMode));
        assertTrue(actual.getUnknownFields().asMap().isEmpty());
    }

    @Test
    void loginKeepsResourceVersionsWhileEnablingAbilityHashes() throws Exception {
        var region =
                RegionInfo.newBuilder()
                        .setGameBiz("hk4e_global")
                        .setClientDataVersion(25722854)
                        .setClientSilenceDataVersion(25353456)
                        .setClientVersionSuffix("data-suffix")
                        .setClientSilenceVersionSuffix("silence-suffix")
                        .build();
        var actual = parse(FIXTURE, "OHMIGHGDCFA", LoginMessages.loginResponse(region));
        assertEquals(true, field(actual, 5));
        assertEquals(25722854, field(actual, 13));
        assertEquals(25353456, field(actual, 8));
        assertEquals("hk4e_global", field(actual, 9));
        assertEquals("data-suffix", field(actual, 1033));
        assertEquals("silence-suffix", field(actual, 906));
        assertTrue(actual.getUnknownFields().asMap().isEmpty());
    }

    @Test
    void presentEmptyAvatarAndWeaponStatesMatchTheNativeWireVector() throws Exception {
        var old =
                AvatarEnterSceneInfo.newBuilder()
                        .setAvatarAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                        .setWeaponAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                        .build();
        var actual =
                parse(
                        FIXTURE, "IALCAEJELHA", Protocol48.outbound("AvatarEnterSceneInfo", old.toByteArray()));
        var expected = parse(FIXTURE, "IALCAEJELHA", HexFormat.of().parseHex("52007a00"));
        assertEquals(expected, actual);
        assertTrue(actual.hasField(actual.getDescriptorForType().findFieldByNumber(10)));
        assertTrue(actual.hasField(actual.getDescriptorForType().findFieldByNumber(15)));
        assertEquals(
                old,
                AvatarEnterSceneInfo.parseFrom(
                        Protocol48.inbound("AvatarEnterSceneInfo", actual.toByteArray())));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void avatarAndWeaponStatesKeepTheirSeparateInitializationFlags(boolean avatarInitialized)
            throws Exception {
        var old =
                AvatarEnterSceneInfo.newBuilder()
                        .setAvatarAbilityInfo(AbilitySyncStateInfo.newBuilder().setIsInited(avatarInitialized))
                        .setWeaponAbilityInfo(AbilitySyncStateInfo.newBuilder().setIsInited(!avatarInitialized))
                        .build();
        var actual =
                parse(
                        FIXTURE, "IALCAEJELHA", Protocol48.outbound("AvatarEnterSceneInfo", old.toByteArray()));
        assertEquals(avatarInitialized, field((Message) field(actual, 10), 1));
        assertEquals(!avatarInitialized, field((Message) field(actual, 15), 1));
        assertEquals(
                old,
                AvatarEnterSceneInfo.parseFrom(
                        Protocol48.inbound("AvatarEnterSceneInfo", actual.toByteArray())));
    }

    @Test
    void enteringAvatarRetainsHashedAbilityNamesAndInstanceIds() throws Exception {
        var ability =
                AbilityAppliedAbility.newBuilder()
                        .setInstancedAbilityId(31)
                        .setAbilityName(AbilityString.newBuilder().setHash(0xf1234567))
                        .setAbilityOverride(AbilityString.newBuilder().setStr("Default"))
                        .build();
        var old =
                AvatarEnterSceneInfo.newBuilder()
                        .setAvatarAbilityInfo(
                                AbilitySyncStateInfo.newBuilder().setIsInited(true).addAppliedAbilities(ability))
                        .setWeaponAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                        .build();
        var actual =
                parse(
                        FIXTURE, "IALCAEJELHA", Protocol48.outbound("AvatarEnterSceneInfo", old.toByteArray()));
        var abilities = (List<?>) field((Message) field(actual, 10), 3);
        assertEquals(1, abilities.size());
        var applied = (Message) abilities.get(0);
        assertEquals(0xf1234567, field((Message) field(applied, 1), 2));
        assertEquals("Default", field((Message) field(applied, 2), 1));
        assertEquals(31, field(applied, 4));
        assertEquals(
                old,
                AvatarEnterSceneInfo.parseFrom(
                        Protocol48.inbound("AvatarEnterSceneInfo", actual.toByteArray())));
    }

    @Test
    void outerSceneInitializationRetainsStatesAndEntityIdentityForEveryAvatar() throws Exception {
        var old =
                PlayerEnterSceneInfoNotify.newBuilder()
                        .setCurAvatarEntityId(0x01000003)
                        .setEnterSceneToken(97);
        for (int i = 0; i < 10; i++) {
            old.addAvatarEnterInfo(
                    AvatarEnterSceneInfo.newBuilder()
                            .setAvatarEntityId(0x01000003 + i)
                            .setWeaponEntityId(0x06000003 + i)
                            .setAvatarGuid(0x100000001L + i)
                            .setWeaponGuid(0x200000001L + i)
                            .setAvatarAbilityInfo(AbilitySyncStateInfo.getDefaultInstance())
                            .setWeaponAbilityInfo(AbilitySyncStateInfo.getDefaultInstance()));
        }
        var actual =
                parse(
                        FIXTURE,
                        "ADALOEEGIPH",
                        Protocol48.outbound("PlayerEnterSceneInfoNotify", old.build().toByteArray()));
        var avatars = (List<?>) field(actual, 2);
        assertEquals(10, avatars.size());
        for (int i = 0; i < avatars.size(); i++) {
            var avatar = (Message) avatars.get(i);
            assertEquals(0x01000003 + i, field(avatar, 2));
            assertEquals(0x06000003 + i, field(avatar, 8));
            assertTrue(avatar.hasField(avatar.getDescriptorForType().findFieldByNumber(10)));
            assertTrue(avatar.hasField(avatar.getDescriptorForType().findFieldByNumber(15)));
            assertTrue(avatar.getUnknownFields().asMap().isEmpty());
        }
        assertEquals(
                old.build(),
                PlayerEnterSceneInfoNotify.parseFrom(
                        Protocol48.inbound("PlayerEnterSceneInfoNotify", actual.toByteArray())));
    }
}
