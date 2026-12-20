package com.bgcast.tv;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * 手机 ⇄ 电视 的传输协议（TCP）。每条消息： [类型:1][长度:4 大端][负载]。
 * 两个仓库里各有一份相同的 Proto.java，修改时请同步。
 */
final class Proto {
    private Proto() {
    }

    static final int TV_PORT = 45888;
    static final int DISCOVERY_PORT = 45889;
    static final String DISCOVER_REQ = "BGCAST_DISCOVER_1";
    static final String DISCOVER_RESP = "BGCAST_HERE_1";
    static final String MAGIC = "BGC1";

    static final int T_HELLO = 0x01;          // 手机→电视： MAGIC \n 配对码 \n 手机名
    static final int T_HELLO_OK = 0x02;       // 电视→手机： 电视名
    static final int T_HELLO_FAIL = 0x03;     // 电视→手机： 原因
    static final int T_SESSION = 0x10;        // [宽:4][高:4]
    static final int T_CONFIG = 0x11;         // H.264 配置包 (Annex-B 的 SPS/PPS)
    static final int T_FRAME = 0x12;          // [标志:1 bit0=关键帧][pts:8][数据...]
    static final int T_AUDIO_FMT = 0x13;      // [采样率:4][声道:1]  (PCM 16bit)
    static final int T_AUDIO = 0x14;          // PCM 数据
    static final int T_TITLE = 0x15;          // UTF-8 应用名
    static final int T_STOP = 0x16;           // 投屏结束
    static final int T_PAUSE = 0x17;          // 手机→电视： [1=暂停 0=继续]（镜像模式下手机离开了所选应用）
    static final int T_KEY = 0x20;            // 电视→手机： [动作:1][键码:4][重复:4]
    static final int T_NEED_KEYFRAME = 0x21;  // 电视→手机： 请求关键帧
    static final int T_GESTURE = 0x22;        // 电视→手机： [种类:1][u:4 float][v:4 float]（0~1 相对坐标）
    static final int T_ROTATE = 0x23;         // 电视→手机： 切换横/竖屏
    static final int T_PING = 0x30;

    // T_GESTURE 的种类
    static final int G_TAP = 1;
    static final int G_SWIPE_UP = 2;          // 手指上滑 = 下一条 / 下一集
    static final int G_SWIPE_DOWN = 3;
    static final int G_SWIPE_LEFT = 4;
    static final int G_SWIPE_RIGHT = 5;
    static final int G_LONG_PRESS = 6;
    static final int G_DOUBLE_TAP = 7;

    static final int MAX_MSG = 8 * 1024 * 1024;

    static byte[] readMsg(DataInputStream in, int[] typeOut) throws IOException {
        int t = in.readUnsignedByte();
        int len = in.readInt();
        if (len < 0 || len > MAX_MSG) {
            throw new IOException("bad message length " + len);
        }
        byte[] b = new byte[len];
        if (len > 0) {
            in.readFully(b);
        }
        typeOut[0] = t;
        return b;
    }

    static void writeMsg(OutputStream os, int type, byte[] payload) throws IOException {
        int len = payload == null ? 0 : payload.length;
        byte[] h = new byte[5];
        h[0] = (byte) type;
        put32(h, 1, len);
        synchronized (os) {
            os.write(h);
            if (len > 0) {
                os.write(payload);
            }
            os.flush();
        }
    }

    static int i32(byte[] b, int o) {
        return ((b[o] & 0xff) << 24) | ((b[o + 1] & 0xff) << 16) | ((b[o + 2] & 0xff) << 8) | (b[o + 3] & 0xff);
    }

    static long i64(byte[] b, int o) {
        return ((long) i32(b, o) << 32) | (i32(b, o + 4) & 0xffffffffL);
    }

    static float f32(byte[] b, int o) {
        return Float.intBitsToFloat(i32(b, o));
    }

    static void putF32(byte[] b, int o, float v) {
        put32(b, o, Float.floatToIntBits(v));
    }

    static void put32(byte[] b, int o, int v) {
        b[o] = (byte) (v >>> 24);
        b[o + 1] = (byte) (v >>> 16);
        b[o + 2] = (byte) (v >>> 8);
        b[o + 3] = (byte) v;
    }

    static void put64(byte[] b, int o, long v) {
        put32(b, o, (int) (v >>> 32));
        put32(b, o + 4, (int) v);
    }
}
