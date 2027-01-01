package emu.grasscutter.net.proto48;

import static emu.grasscutter.net.proto48.ClientPlayMessages48.*;
import com.google.protobuf.ByteString;
import com.google.protobuf.CodedOutputStream;
import com.google.protobuf.UnknownFieldSet;
import emu.grasscutter.net.proto.RetcodeOuterClass.Retcode;
import java.util.List;
import emu.grasscutter.net.packet.BasePacket;

/** Native 4.8 toy messages, absent from the legacy Java schema. */
public final class FairyTalesToyMessages48 {
    private FairyTalesToyMessages48() {}

    public static int opcode(String name) {
        return switch (name) {
            case "FairyTalesToyPlaceReq" -> 24437; // CFHAPPBJOFF
            case "FairyTalesToyPlaceRsp" -> 26928; // LDPLJFIKJKH
            case "GadgetCustomTreeInfoNotify" -> 26909; // PKEEHCINAAO
            case "FairyTalesToyDrawReq" -> 27582; // MHGFPBHMKJB
            case "FairyTalesToyDrawRsp" -> 20465; // CLGBHFOOGOH
            case "FairyTalesGetGiftStockReq" -> 4853; // PFFCOIOJJDO
            case "FairyTalesGetGiftStockRsp" -> 22892; // JPEKOLCIEKB
            case "FairyTalesSetWishListReq" -> 7900; // JGNEFJDPHHD
            case "FairyTalesSetWishListRsp" -> 24981; // NLBKFDHNNHG
            case "FairyTalesGetFriendWishListReq" -> 24443; // EAGEEJMIJCO
            case "FairyTalesGetFriendWishListRsp" -> 9078; // FFPHMEOHJLF
            case "FairyTalesGetRecvGiftListReq" -> 1973; // BBMPLKBAKEE
            case "FairyTalesGetRecvGiftListRsp" -> 9196; // EBNJGGANJEE
            default -> 0;
        };
    }

    public static ToyPacket placementReply(int entityId, int result) {
        return new ToyPacket("FairyTalesToyPlaceRsp", UnknownFieldSet.newBuilder()
                .addField(2, integerField(entityId)).addField(4, integerField(result)).build());
    }

    public static ToyPacket shelfUpdate(int entityId, ByteString tree) {
        return new ToyPacket("GadgetCustomTreeInfoNotify", UnknownFieldSet.newBuilder()
                .addField(5, integerField(entityId)).addField(8, messageField(tree)).build());
    }

    public static ToyPacket drawReply(int area, int count, Retcode result, List<Integer> ids) {
        var fields = UnknownFieldSet.newBuilder().addField(4, integerField(result.getNumber()))
                .addField(5, integerField(area)).addField(7, integerField(count));
        if (!ids.isEmpty()) {
            // 4.8 consumes a packed uint32 list in draw order, including repeated results.
            var bytes = ByteString.newOutput();
            var out = CodedOutputStream.newInstance(bytes);
            try {
                for (int id : ids) out.writeUInt32NoTag(id);
                out.flush();
            } catch (java.io.IOException impossible) { throw new AssertionError(impossible); }
            fields.addField(3, messageField(bytes.toByteString()));
        }
        return new ToyPacket("FairyTalesToyDrawRsp", fields.build());
    }

    public static final class ToyPacket extends BasePacket {
        public ToyPacket(String name, UnknownFieldSet fields) {
            super(opcode(name));
            setData(fields.toByteArray());
        }
    }
}
