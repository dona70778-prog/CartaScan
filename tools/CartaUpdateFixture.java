package it.cartascan.app;

import org.json.JSONObject;
import org.json.JSONArray;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URI;

public final class CartaUpdateFixture {
    static final String TAG="v1.0.0-beta.4", FILE="CartaScan-v1.0.0-beta.4-4.apk";
    static final String URL="https://github.com/dona70778-prog/CartaScan/releases/download/"+TAG+"/"+FILE;
    static final String DIGEST="sha256:0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
    static void require(boolean passed) {
        if (!passed) throw new AssertionError();
    }
    static Object parse(JSONObject json,long installed) throws Exception {
        Method method=CartaUpdate.class.getDeclaredMethod("parseLatest",JSONObject.class,long.class);
        method.setAccessible(true);
        return method.invoke(null,json,installed);
    }
    static void mustReject(JSONObject r) throws Exception {
        try{parse(r,3);throw new AssertionError("Invalid metadata accepted");}
        catch(InvocationTargetException expected){ require(expected.getCause() instanceof Exception); }
    }
    static JSONObject release() throws Exception {
        JSONObject asset=new JSONObject().put("name",FILE).put("browser_download_url",URL)
            .put("state","uploaded").put("digest",DIGEST).put("size",50000000);
        return new JSONObject().put("draft",false).put("prerelease",false).put("tag_name",TAG)
            .put("assets",new JSONArray().put(asset));
    }
    public static void main(String[] args) throws Exception {
        require(CartaUpdate.assetVersion(FILE,TAG)==4);
        require(CartaUpdate.assetVersion(FILE,"v1.0.0-beta.3")==-1);
        require(CartaUpdate.assetVersion("CartaScan-v1.0.0-2147483648.apk","v1.0.0")==-1);
        require(CartaUpdate.assetVersion("CartaScan-v1.0.0-04.apk","v1.0.0")==-1);
        require(CartaUpdate.officialAsset(URI.create(URL),TAG,FILE));
        require(CartaUpdate.officialAsset(URI.create(URL.replace("/CartaScan/","/cartascan/")),TAG,FILE));
        for (String invalid:new String[]{URL.replace("https:","http:"),URL.replace("github.com","github.com.example"),
                URL.replace("github.com","github.com:443"),URL.replace("github.com","someone@github.com"),
                URL.replace("/CartaScan/","/Other/"),URL+"?download=1",URL+"#a",URL.replace("apk","APK"),
                URL.replace("/releases/","/%72eleases/")})
            require(!CartaUpdate.officialAsset(URI.create(invalid),TAG,FILE));
        String blob="https://release-assets.githubusercontent.com/github-production-release-asset/42/550e8400-e29b-41d4-a716-446655440000?token=signed";
        require(CartaUpdate.officialBlob(URI.create(blob)));
        require(CartaUpdate.officialBlob(URI.create(blob.replace("release-assets.","objects.").replace("-asset/","-asset-2e65be/"))));
        require(!CartaUpdate.officialBlob(URI.create(blob.replace("release-assets.githubusercontent.com","raw.githubusercontent.com"))));
        require(!CartaUpdate.officialBlob(URI.create(blob.replace("/github-production-release-asset/","/arbitrary/"))));
        require(!CartaUpdate.officialBlob(URI.create(blob.replace("https:","http:"))));

        require(parse(release(),3)!=null);
        require(parse(release(),4)==null);
        require(parse(release().put("prerelease",true),3)==null);
        require(parse(release().put("draft",true),3)==null);
        JSONObject altered=release();
        altered.getJSONArray("assets").getJSONObject(0).put("digest","");
        mustReject(altered);
        altered=release();
        altered.getJSONArray("assets").getJSONObject(0).put("size",CartaUpdate.MAX_APK+1);
        mustReject(altered);
        altered=release();
        altered.getJSONArray("assets").getJSONObject(0).put("browser_download_url",URL.replace("github.com","example.org"));
        mustReject(altered);
        altered=release();
        altered.getJSONArray("assets").put(altered.getJSONArray("assets").getJSONObject(0));
        mustReject(altered);
        System.out.println("PASS: fixed GitHub origin, known redirect scopes, release/asset matching, version, digest requirements and malformed metadata.");
    }
}
