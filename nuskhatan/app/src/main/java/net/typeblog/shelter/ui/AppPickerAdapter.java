package net.typeblog.shelter.ui;

import android.content.pm.PackageManager;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import net.typeblog.shelter.R;
import net.typeblog.shelter.util.ApplicationInfoWrapper;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

// The apps of the main profile that can be copied
class AppPickerAdapter extends RecyclerView.Adapter<AppPickerAdapter.ViewHolder> {
    static class ViewHolder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView label;
        final TextView action;

        ViewHolder(View view) {
            super(view);
            icon = view.findViewById(R.id.app_icon);
            label = view.findViewById(R.id.app_label);
            action = view.findViewById(R.id.app_action);
        }
    }

    // People mostly come here for a wallet or a bank app, so those are listed first
    private static final String[] WALLET_WORDS = {"pay", "wallet", "bank", "باي", "محفظ", "بنك"};

    private final Consumer<ApplicationInfoWrapper> mOnPick;
    private final List<ApplicationInfoWrapper> mAll = new ArrayList<>();
    private final List<ApplicationInfoWrapper> mShown = new ArrayList<>();
    private final Set<String> mCopied = new HashSet<>();
    private String mQuery = "";

    AppPickerAdapter(Consumer<ApplicationInfoWrapper> onPick) {
        mOnPick = onPick;
    }

    void setData(List<ApplicationInfoWrapper> apps, Collection<String> copied) {
        mAll.clear();
        for (ApplicationInfoWrapper app : apps) if (isWallet(app)) mAll.add(app);
        for (ApplicationInfoWrapper app : apps) if (!isWallet(app)) mAll.add(app);
        mCopied.clear();
        mCopied.addAll(copied);
        filter(mQuery);
    }

    void filter(String query) {
        mQuery = query.trim().toLowerCase(Locale.ROOT);
        mShown.clear();
        for (ApplicationInfoWrapper app : mAll) {
            if (app.getLabel().toLowerCase(Locale.ROOT).contains(mQuery)) mShown.add(app);
        }
        notifyDataSetChanged();
    }

    private static boolean isWallet(ApplicationInfoWrapper app) {
        String label = app.getLabel().toLowerCase(Locale.ROOT);
        for (String word : WALLET_WORDS) {
            if (label.contains(word)) return true;
        }
        return false;
    }

    @Override
    public int getItemCount() {
        return mShown.size();
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new ViewHolder(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        ApplicationInfoWrapper app = mShown.get(position);
        PackageManager pm = holder.itemView.getContext().getPackageManager();
        holder.label.setText(app.getLabel());
        holder.icon.setImageDrawable(app.getInfo().loadIcon(pm));

        // Copying again is how the second copy gets updated, so copied apps stay clickable
        boolean copied = mCopied.contains(app.getPackageName());
        holder.action.setText(copied ? R.string.copied_already : R.string.copy);
        holder.action.setTextColor(holder.itemView.getContext().getColor(
                copied ? R.color.text_secondary : R.color.primary));
        holder.itemView.setOnClickListener((v) -> mOnPick.accept(app));
    }
}
