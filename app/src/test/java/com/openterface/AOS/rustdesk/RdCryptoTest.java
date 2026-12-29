package com.openterface.AOS.rustdesk;

import org.junit.Test;

import java.util.Base64;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

/**
 * Test vectors generated with tweetnacl (same primitives as libsodium, used by RustDesk).
 * Also covers RFC 7748 (X25519) and RFC 8032 (Ed25519) vectors.
 */
public class RdCryptoTest {
    private static byte[] d(String s) { return Base64.getDecoder().decode(s); }
    private static byte[] hex(String s) {
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    @Test public void x25519Rfc7748() {
        assertArrayEquals(hex("c3da55379de9c6908e94ea4df28d084f32eccf03491c71f754b4075577a28552"), RdCrypto.x25519(hex("a546e36bf0527c9d3b16154b82465edd62144c0ac1fc5a18506a2244ba449ac4"), hex("e6db6867583030db3594c1a424b15f7c726624ec26b3353b10a903a6d0ab1c4c")));
        assertArrayEquals(hex("95cbde9476e8907d7aade45cb4b873f88b595a68799fa152e6f8f7647aac7957"), RdCrypto.x25519(hex("4b66e9d4d1b4673c5ad22691957d6af5c11b6421e0ea01d42ca4169e7918ba0d"), hex("e5210f12786811d3f4b7959d0538ae2c31dbe7106fc03c3efc4cd549c715a493")));
    }

    @Test public void boxKeyDerivationAndSharedSecret() {
        byte[] ska = d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=");
        byte[] skb = d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g=");
        byte[] pka = d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg=");
        byte[] pkb = d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00=");
        assertArrayEquals(pka, RdCrypto.boxPublicFromSecret(ska));
        assertArrayEquals(pkb, RdCrypto.boxPublicFromSecret(skb));
        assertArrayEquals(d("MPRd8/izBjyCl95R0rbetvl5OoP0EzAhZVh4oVGRvxU="), RdCrypto.boxBeforenm(pkb, ska));
        assertArrayEquals(d("MPRd8/izBjyCl95R0rbetvl5OoP0EzAhZVh4oVGRvxU="), RdCrypto.boxBeforenm(pka, skb));
    }

    @Test public void secretboxVectors() {
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d(""); byte[] ct = d("Td27Tcli2zjyHSR79A+/0w==");
          assertArrayEquals("seal len 0", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("GQ=="); byte[] ct = d("AggTM0VBVVS+/zBts8lZcwE=");
          assertArrayEquals("seal len 1", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("uO3MW2xE151QboDartlzIw=="); byte[] ct = d("4cyIlXFpP9IcU6J+YsLfJKCENrOb5ylCO+KLUODCj10=");
          assertArrayEquals("seal len 16", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("VnT09rcwZXh26CJWYVvrUDhLEziDp1Kqgn6YQQSitQ=="); byte[] ct = d("qUKMp0TWFk0vMCrCLH7J0U4dDh5Ak5unHWQp3C9AFy4zBQ3BI9jL1FWw69ABiNg=");
          assertArrayEquals("seal len 31", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("HBe5gKG4nml5wabNQHjDjgy9V44/04szOeCvIpcVEgI="); byte[] ct = d("XwjLDv1NW5G0DWi8BnkqNgR+Q2hWG2C2Ek2tRw5jP/AH80l3n6wSTe4u3LOSP38a");
          assertArrayEquals("seal len 32", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("IMcxb3PnobC04NmEK4e68OQYus2Y6ztVHLl9CsiRpNT4nIEEA+YL5Wxdr/0F0oD6vpdhxwesUsZu+mR+PsdT"); byte[] ct = d("THEpkuxceoXTrtK+1qHVfTiuy4eERF9v32zSDmWcRo7vVqQ0OJSiK8t3DpvNu8nMRYj9HQS7kHKDD0Pi3YwfDdgOYNLQ2rauq3CWWQNWkg==");
          assertArrayEquals("seal len 63", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("5mpYY4j+oAAOIrvHLiZAOYpLdS9AZIaXouiDh5uEZ2sfRVoqemFEjfWt73nFYkqU/f4b9rD3m6GY9veX6r+JQA=="); byte[] ct = d("vcNU6Dsf5wCK/MOfE3ktQP4Doot/XV7fZa6wTWA9vEeBBWvW4Bsf6XUm8BaergpzolEmM3083xoa/wNmHTzVY5tnGuNngX/JXXwFsNcuSN4=");
          assertArrayEquals("seal len 64", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("rQ2AuAPOTP2Xzn+wAOx3sDMb8d5LXxX8ivtLQPlfT2Z8+NmNfFw+X7hNQJ7wHv9s0QQk9sk0npLbVasbMIaIyOg="); byte[] ct = d("Ff/N1Lj68Orn8o8BJySwzLVkelD0bbIi/EJ0Ok73i844Ve8n6yCMgl01ONH8dSJ+weyllHsBpchXH6yBKEBgm7edJeMeQnr6Ht9ZPA0XSVYp");
          assertArrayEquals("seal len 65", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("QMxeG20kFDgLU8qSPIXm4x4k/oBc79EptqYhnesIDiyn6IBRA0M47tDcXUIQHJ3vPUUSwDr+16EH2/9aaeXdAudZ2a8nZ2aFSa6lJm3QSpIWWepRMyWjuLjCrtAiTQ+G0qYnuimt6F7/2O1gPhAqvqkDczgAc4eNAh8of9JV/t7rpO5FoxXA4IQmt0III6c7Qw0hZIIVsX3xnoHfI5xFyWb0TUNRRwXr2S/NE+GXFbtpf93jcecli/ljTxbu/HsvW26pz6NBr0Q="); byte[] ct = d("PeD2td629kgBSLAYaGqcglilpPOah+rnYN/BGHKeGp0VauB5/JBIV2FoUgzuImM0Gvz8SAQeo3k/jrFdyEICGFvcE9XtiDPJwlENfVR0HJwmHPB78o29oSW2l2SQCgC6Fb7pfA/ZuuZykVilBn2hdg2qpHxDNVV0wuG3qDVZtMBHNlRvzVz3gPalsoViaMqP/30nDVRyiN4Z1viYmgROMHBTbnoS9SjMT8wKjI6j90zwg1gDV7jay1RmoS1z4NHmK1pNOwc9r836S4NhobQsFaTZeuVGsu7k");
          assertArrayEquals("seal len 200", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        { byte[] key = d("xn7f1p2GVoFsqT3cK/wo+vFKyuUArfGA/0CIy+4Dj8Y="); byte[] nonce = d("jCFVFAP0LJ8yiobxHJltTNvsxFeKAux1"); byte[] msg = d("9e+qYgLtHJDDl/HMrJQfqbl/pRTKJYXdkqzX2nE66LMEbM3PjIPHb0e9FNN2W/U8WZ2q6DHEdBg8DpEMu7xCBe6i2ljhtKSI7P7BfGusBoi1yWaHh+xMtL/JxT3iRznM8Oo093FAmANxpW2qijUhHywB9pOetiCrDcJzzHdRg6rhejqV8N31Q7egqj8cpKXHJDsf5/IItUpblAsf1bzdzo+480SsDQ/MVmgSdC5gqiwa69mQW/3y43zTR90kkmMA1bjIXm8qdVC9wRBPUFjvUSoqxWCNUWBfIOirTuPvpi3WZuVdXDrex+MaogwVNvPutE6QLH8hOYaX/5fN5GPG/ycvKkDq/CjLfWVCQo2ZN2TZWsnzIWe3riSAVGhtlVn/ssFlrMMARVYVT00jV93ZLD/03V77Vvz2GBRHSUHufhk1o/Q4EjkqIQid7z1FEsA6/tehB0fskqQg5fQIiQDg5lfynVglCbhqSzdOtb4ueQRhlVRDNADyznrCcOU+5si+ti8ZH38lGCbp9XFBn9BE+Bqt+DccgBSr38yHAnBRW0J2pQRWJ/L4UxfrM6l+/afW3qZmvRhVZ8Yby3dPAi8w3mj6E/VoIO4gauxGmIIkHpAa3HYIxnaxgV3PPTekrX6tGUdGDFUKF9LadG+BJgfQl7uiRn+8AtjYX5nYzuvMXAaQEYugURbtzvW4flm71AHtwwmWLC2McC+wOLsecz+2/WZKdJRNYkn6scSaRTeg3Zn/9sAVTgtKT1uQ1of1zf29+w5UFdEveQ5Nt6Zu9uIsRbhGiRURYT9cg7XMnIxUE7abNXyZ3eoocZcVu2kTFyDNt82a8nQM5Xa1b+1DY30SfxqC/FdJTg8432NdAsEt3R3bbjTDuJ3E1cc13coYshYPef/fpOocOIlrCbUfX7TMTzPJjruUe722SYY1eKv/SIHCof1bykB5XttGPghzNcrbFIufVTxdnVtaoSzZm+pv+7B2pwLahhIsV1rxTnv7AznODXf6jxmQHREOfDV4GOyAAnUgP/BmWUbkItVi0AqOJ7HX1zyidES0uqyImTuZBeGUG69z74H0XlKbFWvbhKer4caTjBN1e7mhUB7ySxc+9tCJmofyaIWerWPpvft6QUx5u4qPm9AWx6L6JjLMd/oRWojTpIxt7yyjZ4/n3bTzFnuVXPm9SgjR5BQ43C4xLFtw9e0Ne+iygivVGvkFaciq/QgHGAL7N4aEZIR6FbVNQjk8xB+6yMlzDhwynFKw95uhmPb3l+q/iUANQX4sJaiInHAy5dAvINYJokb96PftlDPmHYgX+qG8O05lMJ/iaeRDtq1rOuH8Dg=="); byte[] ct = d("bnDZnxLHjQ48MxcIVIwDQu2GUIr1TuJPqBv6RuKP49eyMbvtaloco0VipEt0EIWruXix1oveXPio7/jMrgVqyz8Eq/3mspBw+YRjK4Ytg5sv5/OMNF5/rIDm8z6Wdkygti5lqrsQVep1mjNIxneXPC/mtzEb2CUpTJw3YoF8v2HCNNHEU5lQpvl46TbHbLf79aPz3Qe6vX0qUOXljoNMzBdlUPli6Cz75caATHiDb0sZz+YEqvLQ7Nshfkq8F25xWM5JSC0neKV/+4uqa9o0OioPG3SK2TTwc+4f/dC7HjdRFJ6hC8apT/dINuyax3RhegiFWny1qvcun7Evp8cxWswhKsBhVKBnAqV79sKY3eQ6Ok1GQ128wjrbSI2GboMgeI4vkC4Ma6uHqNq8cMwNULq+WCKpNpN6Ye/TR1DGU8KPNSPmkoNLIBLc4feih0m609gujHILiaao0zjB5f4lgdmjOed2PJLDaAJmnxoySGnhgT4SE2Xl2X+/oIMmqr+C2YD62wA9iCky5S7HMV6YqwR46jyNcoMnJYrh26GW4ajNjeVzbvSwnlJZZbI2FEyFY+uAEpcVITa9piwL1gQJ9MwM47aTmTU0vLU/RGezX3TptDfHmDCo3EYsSAp+M0SeuOFhXSkb4F/ZPLdXZmFdYIIVDnpixoFMOPPy9Obb5lWvX4qg06f9C+NMHmOrSvPNStI26dUhEylBi7noaI7zqVLsxWcqlJWhc07q8LScmHIpaawOQLc2jxqH43NbofRnKKRr6lElRvki8hfadd4+jDfeqsyhYbBQYmzLrKBl4CRWq16HSi1Yp0WuPnHGR/NFEafSV/UbUCNmCJ+pR3GwZ5GS8PHPon+zaqAlBuDfNZvskCXqqMvXeur3xLVcE76t/Y5T9N9jzH3Ywx2AQzwp+QK1i4TqxejBjy9R79X9oy+iIlLDPRlCDoZUmYOOBA5aKrgTczTCPWmqmELl/YaQolsE6EysbViUqF12xn+Gfe50yEyXQdvgt8CYwvGtQe89bC3bTPPxO9SvYJT7D4yi7508u9YajLZzvvN5LBHgLHiR2+DxiIFpTMUlFcYiIjSYIlkaXkj/OnqEdjCsPjZTGYtpLQRvmUBnOPKUSFCOfm1yepPKofNIiHQKNZj0xCICCK/zh7XB0OVy3hfNmKxyNmCIu+MvKJU1CzJ7GsMIPF4KN6lh4JJbdlMhgJzAho57qPC+dbQmM4p5pgjoxZHTLKsNauDNy0m43COYA8yWQEuOdaFOWosdbSnGc+poLFTxTEtllyq6bHhWa7UDav8pthPP/Oz/7OtcBz+WVu3FfkSFLkxSrr9IWhzQc/D4jRzL6xUY5PCxbd4=");
          assertArrayEquals("seal len 1000", ct, RdCrypto.secretboxSeal(key, nonce, msg));
          assertArrayEquals("open len %d", msg, RdCrypto.secretboxOpen(key, nonce, ct));
          if (ct.length > 0) { byte[] bad = ct.clone(); bad[bad.length - 1] ^= 1; assertNull(RdCrypto.secretboxOpen(key, nonce, bad)); } }
        byte[] key = RdCrypto.randomBytes(32);
        byte[] nonce = RdCrypto.randomBytes(24);
        byte[] sealed = RdCrypto.secretboxSeal(key, nonce, new byte[0]);
        assertEquals(16, sealed.length);
        assertEquals(0, RdCrypto.secretboxOpen(key, nonce, sealed).length);
    }

    @Test public void boxSealOpenVectors() {
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d(""); byte[] ct = d("9IpmPTBtbfJ76riGj4YLgA==");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d("Sw=="); byte[] ct = d("bBUVy41FgB6Ciz5VNqq1RM8=");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d("TyxcD+J6thMxG7jExZqdvs1JyZmnts3o5bfW68eMIuM="); byte[] ct = d("wayhgMbimTnsRdG9Lwag/svA8bd3441EX/R3Z+d2cr1yMXjlTwDBMM368DpwgwKU");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d("7bO6+3zcmLM8O3QljZQbJzSzHCu2pBpkemkTwYdXzsSg9NancnjTl2uzKf59umk="); byte[] ct = d("rSSP/RJndMqlS5HOPO4kM2lfF0PpRaPkUtS7hq949CSLy61XXhIWvFIkNRAwWO6zbrK5uTQhpHdFKJJlww+u");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d("tFUJdhxvDLnVndTdJiyw14vjq1EYhxovOTA9sS6vaOC32SDzYocziG4/ujL+vZ5s"); byte[] ct = d("r6VPsFZC1M38z+ugpBsI3jC5pM6J9jfuu3IbfgTAX9Q0mxot8DEW9xF9G2CZoEiXeZ9P7STeRGhApAGpQAhZqA==");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d("evhYP+rSxjd4FlI0yPRvWvqfeIiKzYe0fQ79KRfWXGXapyLqRP/RNtdg58sRSOYndA=="); byte[] ct = d("WLfNwbnXlF5Aj0FwMkSdrP4U9Yd/S/1gFvmdl+oYgFlF58n0YnuLbFVD2/ig2XwSFOFN9AKmptb5+1xQr/0h468=");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
        { byte[] nonce = d("+JMHnXizhq3GGIBjplsH3gXO/glUcWXk"); byte[] msg = d("6WWy4Noed8GnZ4yyREDxs7GppsTuoqvl+ysAFthEpVeF7S67X5GntDOcqzYkB9EyB3s5R5nPfRW0RldiqENHW+MtENBE+Bqt+DeIHrEqmmOtEpG9LS2ranEdt5XLS7LYJJWZmEi6K5T5fCqM9ppVP//UbG/T6S7bNJtdQ+GpuGaa0/8GHtjx4sPcs6e9hHLD4DWYu702JjUwglOcYcTSp/Er/JTn2n9bonnF83CIqKisLh+KsKuPA2uBdpVfLla+Csi1adCZ+X9fJGqcuAnriaE+fEYawx3TIyzh+e2+gWyeUbvY0dJxjavaEAmufncxRrUR8aEP/nVwzX/+8y/UymsJn30DEZsnbxSdDBhri8NFmszyhIAxhlNM0zU7eWEQ3rIL1/62kElaR7Io"); byte[] ct = d("wDJuQHXOnmB270yvLEtNIm2JH1hPh0yWyYhDEWasHrAO0Re4BhSnPdNmJsdvS4UgS6tBpRnI0FQdBxCtmrIW9tzH0cq/jKsnUHGAyNWdZwvY/UE+W1TfX2j1GFIhg51f75u378uLFkCqnhUFn3VDEqHyUDNWaUwzkeftc1OoL3W+woPGZvLzp9qMHwuU8b6shEjqH7gQg7//p0V2IEiIpSOYwLa38Pp1anLp6SoKPFd+2Od7MfUg1dT0pux+muHcV5/fSRt8vPl20pgM/4kRiwit56rJHwsSVXQ4xycr+hJWvRfH/i2gjYjYn5yFp+rkJaE5/Ry5auT3co2gJaYcPvMGKjdU6vkSeMGCyr7Msj3VoJbA0k0WTVvR6lm8PI0vyTmtw/iVv+6rlltHZ0E7ARfP7ey/yiFJ6OguHQ==");
          assertArrayEquals(ct, RdCrypto.boxSeal(d("qMHSifKMd6jl7qy4kYpvTXs3q0foyZ9lrIAOuITbS00="), nonce, msg, d("bE6481pOabEkX6aqlW2c/I5yvXUEsCPj2s7pMaQuck0=")));
          assertArrayEquals(msg, RdCrypto.boxOpen(d("x1o8wsF/SqB4y72hIfAKbFp/qxkJZ0H0S9RpGfFYFVg="), nonce, ct, d("MvBM53Iy4zbj5lVXvrxBaqJxewkv37aMyGndjCzOr8g="))); }
    }

    @Test public void boxKeypairRoundTrip() {
        byte[][] a = RdCrypto.boxKeypair();
        byte[][] b = RdCrypto.boxKeypair();
        byte[] nonce = new byte[24];
        byte[] msg = "session-key-32-bytes-material!!".getBytes();
        byte[] sealed = RdCrypto.boxSeal(b[0], nonce, msg, a[1]);
        assertArrayEquals(msg, RdCrypto.boxOpen(a[0], nonce, sealed, b[1]));
        assertNull(RdCrypto.boxOpen(a[0], nonce, sealed, RdCrypto.boxKeypair()[1]));
    }

    @Test public void ed25519Rfc8032Vectors() {
        { byte[] seed = d("nWGxne/9WmC6hEr0kuwsxERJxWl7MmkZcDusAxyuf2A="); byte[] msg = d(""); byte[] pk = d("11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo="); byte[] sig = d("5VZDAMNgrHKQhuLMgG6CioSHfx645dl02HPgZSJJAVVfuIIVkKM7rMYeOXAc+bRr0lv18FlbviRlUUFDjnoQCw==");
          assertArrayEquals(pk, RdCrypto.ed25519PublicKey(seed));
          assertArrayEquals(sig, RdCrypto.ed25519Sign(seed, msg)); }
        { byte[] seed = d("nWGxne/9WmC6hEr0kuwsxERJxWl7MmkZcDusAxyuf2A="); byte[] msg = d("cg=="); byte[] pk = d("11qYAYKxCrfVS/7TyWQHOg7hcvPapiMlrwIaaPcHURo="); byte[] sig = d("G3mrxBWjTv5ZFbTBtT0kNecxs8ktC6RA3inKspmfqIW9DrPHHf2N9vvs+MDvQD6JAt7I4qvQCrmwSx3wJ5KWCQ==");
          assertArrayEquals(pk, RdCrypto.ed25519PublicKey(seed));
          assertArrayEquals(sig, RdCrypto.ed25519Sign(seed, msg)); }
        { byte[] seed = d("xaqN9D+fg3vtt0QvMdy3sWbThTUHbwlLhc46LgtEWPc="); byte[] msg = d("r4I="); byte[] pk = d("/FHNjmIYoaONpH7QAjDwWAgW7RO6MwOsXeuRFUiQgCU="); byte[] sig = d("YpHWV97sJAJIJ+acOr4BowzlSKKEdDpEXjaA19taw6wY/5tTjRbykK5n92CYTcZZSnwV6XFu0o3AJ77O6h7ECg==");
          assertArrayEquals(pk, RdCrypto.ed25519PublicKey(seed));
          assertArrayEquals(sig, RdCrypto.ed25519Sign(seed, msg)); }
    }

    @Test public void poly1305Rfc8439Vector() {
        byte[] key = hex("85d6be7857556d337f4452fe42d506a80103808afb0db2fd4abff6af4149f51b");
        byte[] msg = "Cryptographic Forum Research Group".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        byte[] tag = RdCrypto.poly1305(key, msg, 0, msg.length);
        assertArrayEquals(hex("a8061dc1305136c6c22b8baf0c0127a9"), tag);
    }
}