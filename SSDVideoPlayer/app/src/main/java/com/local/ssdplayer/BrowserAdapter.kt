package com.local.ssdplayer

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class BrowserAdapter(
    private val onItemClick: (BrowserEntry) -> Unit
) : RecyclerView.Adapter<BrowserAdapter.EntryViewHolder>() {

    private var items: List<BrowserEntry> = emptyList()

    fun submitList(newItems: List<BrowserEntry>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): EntryViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_browser_entry, parent, false)
        return EntryViewHolder(view)
    }

    override fun onBindViewHolder(holder: EntryViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class EntryViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivIcon: ImageView = itemView.findViewById(R.id.ivIcon)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
        private val tvMeta: TextView = itemView.findViewById(R.id.tvMeta)
        private val tvBadgeSub: TextView = itemView.findViewById(R.id.tvBadgeSub)
        private val tvBadgeResume: TextView = itemView.findViewById(R.id.tvBadgeResume)

        fun bind(entry: BrowserEntry) {
            when {
                entry.isParentLink -> {
                    ivIcon.setImageResource(R.drawable.ic_folder)
                    tvTitle.text = ".. (ย้อนกลับไปโฟลเดอร์ก่อนหน้า)"
                    tvMeta.text = entry.file.absolutePath
                    tvBadgeSub.visibility = View.GONE
                    tvBadgeResume.visibility = View.GONE
                }
                entry.isDirectory -> {
                    ivIcon.setImageResource(R.drawable.ic_folder)
                    tvTitle.text = entry.file.name
                    tvMeta.text = "โฟลเดอร์"
                    tvBadgeSub.visibility = View.GONE
                    tvBadgeResume.visibility = View.GONE
                }
                else -> {
                    ivIcon.setImageResource(R.drawable.ic_video)
                    tvTitle.text = entry.file.name
                    val ext = entry.file.extension.uppercase()
                    tvMeta.text = "$ext  •  ${StorageHelper.formatSize(entry.sizeBytes)}"
                    tvBadgeSub.visibility = if (entry.hasSubtitle) View.VISIBLE else View.GONE
                    if (entry.resumePositionMs >= 10_000L) {
                        val posText = StorageHelper.formatDuration(entry.resumePositionMs)
                        val durText = StorageHelper.formatDuration(entry.durationMs)
                        tvBadgeResume.text = "ค้างไว้ $posText / $durText"
                        tvBadgeResume.visibility = View.VISIBLE
                    } else {
                        tvBadgeResume.visibility = View.GONE
                    }
                }
            }

            itemView.setOnClickListener {
                onItemClick(entry)
            }
        }
    }
}
