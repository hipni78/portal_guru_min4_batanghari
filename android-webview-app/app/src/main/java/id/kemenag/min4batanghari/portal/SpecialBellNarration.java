package id.kemenag.min4batanghari.portal;

import java.util.ArrayList;
import java.util.List;

/** Splits a special announcement on word boundaries without dropping any characters. */
final class SpecialBellNarration {
    static List<String> split(String text, int limit) {
        if(text==null||text.isEmpty())throw new IllegalArgumentException("empty narration");
        if(limit<2)throw new IllegalArgumentException("invalid limit");
        ArrayList<String> parts=new ArrayList<>();
        int start=0;
        while(start<text.length()){
            int end=Math.min(start+limit,text.length());
            if(end<text.length()){
                int boundary=end;
                while(boundary>start+limit/2&&!Character.isWhitespace(text.charAt(boundary-1)))boundary--;
                if(boundary>start&&Character.isWhitespace(text.charAt(boundary-1)))end=boundary;
                if(Character.isHighSurrogate(text.charAt(end-1)))end--;
            }
            parts.add(text.substring(start,end));
            start=end;
        }
        return parts;
    }
}
