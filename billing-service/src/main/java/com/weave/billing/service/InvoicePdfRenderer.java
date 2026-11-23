package com.weave.billing.service;
import static com.weave.billing.dto.BillingDtos.InvoiceView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class InvoicePdfRenderer {
 public byte[] render(InvoiceView invoice) {
  try { var out=new ByteArrayOutputStream(); var offsets=new ArrayList<Integer>(); write(out,"%PDF-1.4\n");
   obj(out,offsets,1,"<< /Type /Catalog /Pages 2 0 R >>"); obj(out,offsets,2,"<< /Type /Pages /Kids [3 0 R] /Count 1 >>");
   obj(out,offsets,3,"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>");
   obj(out,offsets,4,"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
   String text="BT /F1 16 Tf 50 780 Td (WEAVE INVOICE) Tj 0 -30 Td /F1 11 Tf (Invoice: "+escape(invoice.id().toString())+") Tj 0 -20 Td (Subtotal: "+invoice.subtotal()+") Tj 0 -20 Td (Tax: "+invoice.tax()+") Tj 0 -20 Td (Total: "+invoice.total()+") Tj ET";
   obj(out,offsets,5,"<< /Length "+text.getBytes(StandardCharsets.US_ASCII).length+" >>\nstream\n"+text+"\nendstream");
   int xref=out.size(); write(out,"xref\n0 6\n0000000000 65535 f \n"); for(int x:offsets) write(out,String.format("%010d 00000 n \n",x));
   write(out,"trailer << /Size 6 /Root 1 0 R >>\nstartxref\n"+xref+"\n%%EOF\n"); return out.toByteArray();
  } catch(IOException e){throw new UncheckedIOException(e);} }
 private void obj(ByteArrayOutputStream o,List<Integer>x,int n,String body)throws IOException{x.add(o.size());write(o,n+" 0 obj\n"+body+"\nendobj\n");}
 private void write(ByteArrayOutputStream o,String s)throws IOException{o.write(s.getBytes(StandardCharsets.US_ASCII));}
 private String escape(String s){return s.replace("\\","\\\\").replace("(","\\(").replace(")","\\)");}
}
