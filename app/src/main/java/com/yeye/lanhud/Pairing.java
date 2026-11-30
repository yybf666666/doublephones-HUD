package com.yeye.lanhud;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public final class Pairing {
    public static String validate(String value) {
        String code=value==null?"":value.trim();
        if(!code.matches("[A-Za-z0-9_-]{6,32}"))throw new IllegalArgumentException("配对码需为 6～32 位字母、数字、下划线或短横线，区分大小写");
        return code;
    }
    public static String random(){return Base64.getUrlEncoder().withoutPadding().encodeToString(Wire.secret());}
    /** Deliberately invoked on connection workers, not the Android UI thread. */
    public static byte[] derive(String code) throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(validate(code).toCharArray(),"LanHUD custom pairing v3".getBytes(StandardCharsets.US_ASCII),120000,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        finally{spec.clearPassword();}
    }
    private Pairing(){}
}
