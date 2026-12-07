package org.shiva.video;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class TransferRateTest {
    @Test public void derivesRateFromNewBytesAndClearsItWhenStalledOrReset(){
        TransferRate rate=new TransferRate();
        assertEquals(0,rate.measure(10_000,1_000));
        assertEquals(2_000,rate.measure(14_000,3_000));
        assertEquals(2_000,rate.measure(14_000,5_000));
        assertEquals(0,rate.measure(14_000,7_000));
        assertEquals(1_000,rate.measure(15_000,8_000));
        assertEquals(0,rate.measure(0,9_000));
    }

    @Test public void estimatesOnlyForKnownRemainingBytes(){
        assertEquals(4,TransferRate.remainingSeconds(10_000,13_500,1_000));
        assertEquals(-1,TransferRate.remainingSeconds(10_000,-1,1_000));
        assertEquals(-1,TransferRate.remainingSeconds(10_000,12_000,0));
        assertEquals(-1,TransferRate.remainingSeconds(12_000,12_000,1_000));
    }
}
