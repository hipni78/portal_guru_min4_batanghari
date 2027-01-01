package id.kemenag.min4batanghari.portal;
public class LongNarrationCheck {
  public static void main(String[] args){
    String text="Assalamualaikum. " + "Pengumuman untuk seluruh guru MIN 4 Batang Hari. ".repeat(53) + "Wassalamualaikum warahmatullahi wabarakatuh.";
    String emoji="abc😀".repeat(170);
    for(String value:new String[]{text,emoji,"x".repeat(3000)}){
      var parts=SpecialBellNarration.split(value,350);
      if(!String.join("",parts).equals(value))throw new AssertionError("text lost");
      if(parts.stream().anyMatch(p->p.length()>350||Character.isHighSurrogate(p.charAt(p.length()-1))))throw new AssertionError("invalid part");
      System.out.println("PASS Java: " + value.length()+" chars, "+parts.size()+" chunks, exact text preserved");
    }
  }
}
