package it.cartascan.app;

import java.io.File;
import java.util.Arrays;

public final class PasswordPdfFixture {
    public static void main(String[] args) throws Exception {
        File input=new File(args[0]), output=new File(args[1]);
        char[] weak="short".toCharArray();
        boolean refused=false;
        try{PasswordPdf.encryptGenerated(input,output,weak);}catch(java.io.IOException e){refused=true;}
        if(!refused||output.exists())throw new AssertionError("Weak password produced output");
        if(!Arrays.equals(weak,new char[weak.length]))throw new AssertionError("Password was not cleared");
        char[] password="CartaScan-test-42!".toCharArray();
        PasswordPdf.encryptGenerated(input,output,password);
        if(!Arrays.equals(password,new char[password.length]))throw new AssertionError("Password was not cleared");
    }
}
