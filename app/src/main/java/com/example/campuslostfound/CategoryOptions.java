package com.example.campuslostfound;
import android.content.res.ColorStateList;
import android.view.View;
import androidx.core.content.ContextCompat;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
final class CategoryOptions {
    static final String[] CATEGORIES={"雨具","證件","電子產品","衣物","文具","其他"};
    static Chip add(ChipGroup group,String label,boolean checkable) {
        Chip c=new Chip(group.getContext());
        c.setId(View.generateViewId());c.setText(label);c.setTag(label);
        c.setCheckable(checkable);c.setEnsureMinTouchTargetSize(true);
        int[][] states={{android.R.attr.state_checked},{}};
        c.setChipBackgroundColor(new ColorStateList(states,new int[]{ContextCompat.getColor(group.getContext(),R.color.home_green),ContextCompat.getColor(group.getContext(),R.color.home_surface)}));
        c.setTextColor(new ColorStateList(states,new int[]{ContextCompat.getColor(group.getContext(),R.color.home_on_green),ContextCompat.getColor(group.getContext(),R.color.home_ink)}));
        c.setCheckedIconTint(ColorStateList.valueOf(ContextCompat.getColor(group.getContext(),R.color.home_on_green)));
        group.addView(c);return c;
    }
    static String selected(ChipGroup group) {
        View v=group.findViewById(group.getCheckedChipId());
        return v==null?null:(String)v.getTag();
    }
    static void choose(ChipGroup group,String tag) {
        for(int i=0;i<group.getChildCount();i++)if(tag!=null&&tag.equals(group.getChildAt(i).getTag()))group.check(group.getChildAt(i).getId());
    }
}
