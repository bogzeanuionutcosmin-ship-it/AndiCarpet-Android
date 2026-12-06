package org.shiva.video;

public final class LockSessionTest {
    private static void check(boolean value){if(!value)throw new AssertionError();}
    public static void main(String[] args){
        LockSession s=new LockSession();
        check(!s.unlocked()&&s.begin()==-1);s.resume(0);
        long first=s.begin();check(first>0&&s.authenticating()&&s.begin()==-1);
        check(s.complete(first,false,1)&&!s.unlocked());
        long second=s.begin();check(!s.complete(first,true,2)&&!s.unlocked());
        s.pause();check(!s.unlocked());check(s.complete(second,true,3)&&!s.unlocked());s.resume(4);check(s.unlocked());
        s.pause();s.resume(5);check(!s.unlocked());long third=s.begin();s.pause();s.complete(third,true,6);s.resume(6007);check(!s.unlocked());
        long fourth=s.begin();s.destroy();check(!s.complete(fourth,true,6008)&&!s.unlocked());
        LockSession other=new LockSession();other.resume(0);check(!other.unlocked());
        System.out.println("PASS: lock session cancellation, stale callback, credential-return window, background relock and activity isolation");
    }
}
