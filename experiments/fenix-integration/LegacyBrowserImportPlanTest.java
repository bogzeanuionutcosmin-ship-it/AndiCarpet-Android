package org.shiva.video;

public final class LegacyBrowserImportPlanTest {
    private static void check(boolean value,String label){if(!value)throw new AssertionError(label);}
    public static void main(String[] args){
        BrowserSession legacy=new BrowserSession();
        BrowserSession.Page one=legacy.add("https://example.invalid/first?q=ordinary");
        legacy.rename(one,"First fixture");
        BrowserSession.Page two=legacy.add(one.url);legacy.rename(two,"Duplicate tab, distinct identity");
        legacy.select(two);
        for(int i=0;i<80;i++)legacy.add("https://example.invalid/tab/"+i);
        String[] unsafe={"https://accounts.google.com/", "https://example.invalid/login.php", "https://example.invalid/callback?st%61te=secret", "https://example.invalid/#access_token=secret", "https://example.invalid/file?X-Amz-Signature=secret", "https://example.invalid/?password=secret", "https://login.microsoftonline.com/", "https://example.invalid/verify/account",
            "https://example.invalid/callback/opaque",
            "https://example.invalid/?%2573tate=secret",
            "https://example.invalid/#access%255ftoken=secret",
            "https://example.invalid/%2570assword-reset/opaque",
            "https://example.invalid/?next=https%253A%252F%252Fexample.invalid%252F%253Fcode%253Dsecret"};
        for(String url:unsafe){legacy.add(url);legacy.bookmark(url,"Do not import");}
        legacy.bookmark("https://example.invalid/mark","Saved fixture");
        check(!LegacyBrowserImportPlan.allowed("http://example.invalid/"),"HTTPS only");
        check(!LegacyBrowserImportPlan.allowed("https://user:pass@example.invalid/"),"no userinfo");
        check(!LegacyBrowserImportPlan.allowed("file:///private"),"no local URI");
        LegacyBrowserImportPlan plan=LegacyBrowserImportPlan.from(legacy);
        check(plan.tabs.size()==82,"no small legacy tab cap; preserve duplicate tab instances");
        check(plan.skipped==unsafe.length*2,"skip all sensitive metadata");
        check(plan.tabs.get(0).url.equals(one.url)&&plan.tabs.get(0).title.equals("First fixture"),"preserve title and order");
        check(plan.tabs.get(1).url.equals(one.url)&&!plan.tabs.get(1).id.equals(plan.tabs.get(0).id),"duplicate URL has different ID");
        check(plan.previousSelection.equals(plan.tabs.get(1).id),"retain active tab ID in plan without selecting it");
        check(plan.bookmarks.size()==1&&plan.bookmarks.get(0).title.equals("Saved fixture"),"bookmarks metadata");
        check(plan.tabs.get(0).id.equals(LegacyBrowserImportPlan.from(legacy).tabs.get(0).id),"stable retry identity");
        check(legacy.pages().size()==83+unsafe.length&&legacy.selected()==two,"source snapshot unchanged");
        check(LegacyBrowserImportPlan.allowed("https://example.invalid/?q=100%25"),"ordinary percent search");
        check(LegacyBrowserImportPlan.allowed("https://example.invalid/article#chapter-2"),"ordinary anchor");
        check(plan.sameMetadata(LegacyBrowserImportPlan.from(legacy)),"unchanged reviewed metadata");
        check(!plan.sameMetadata(null),"missing current metadata rejected");
        legacy.rename(one,"Changed title");
        check(!plan.sameMetadata(LegacyBrowserImportPlan.from(legacy)),"same count but changed tab metadata rejected");
        legacy.rename(one,"First fixture");
        legacy.bookmark("https://example.invalid/mark","Changed bookmark");
        check(!plan.sameMetadata(LegacyBrowserImportPlan.from(legacy)),"same count but changed bookmark metadata rejected");
        legacy.bookmark("https://example.invalid/mark","Saved fixture");
        legacy.select(one);
        check(!plan.sameMetadata(LegacyBrowserImportPlan.from(legacy)),"changed source selection requires review");
        legacy.select(two);
        check(plan.sameMetadata(LegacyBrowserImportPlan.from(legacy)),"original metadata restored");
        check(!plan.sameMetadata(LegacyBrowserImportPlan.unavailable(true,false)),"new lock rejects reviewed plan");
        check(LegacyBrowserImportPlan.unavailable(true,false).tabs.isEmpty(),"locked plan contains no URLs");
        check(LegacyBrowserImportPlan.unavailable(false,true).bookmarks.isEmpty(),"completed plan has no metadata");
        System.out.println("PASS: metadata migration plan, 82 tabs, sensitive URLs excluded, deterministic retry and source preservation.");
    }
}
