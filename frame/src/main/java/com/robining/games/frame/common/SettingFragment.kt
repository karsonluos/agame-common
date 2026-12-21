package com.robining.games.frame.common

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import cn.karsonluos.aos.common.base.KsBaseFragment
import com.robining.games.frame.databinding.FragmentSettingBinding
import com.robining.games.frame.databinding.LayoutSettingItemBinding
import com.robining.games.frame.feedback.FeedBackManager
import com.robining.games.frame.utils.AppUtil

class SettingFragment : KsBaseFragment() {
    companion object {
        fun newInstance(): SettingFragment {
            return SettingFragment()
        }
    }

    private val mView by lazy {
        FragmentSettingBinding.inflate(layoutInflater)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return mView.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        mView.vgBgm.visibility = if (GameContext.supportBgm) View.VISIBLE else View.GONE
        mView.sliderBgm.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                FeedBackManager.bgmVolume = value
            }
        }
        mView.sliderBgm.value = FeedBackManager.bgmVolume
        mView.sliderSound.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                FeedBackManager.soundVolume = value
            }
        }
        mView.sliderSound.value = FeedBackManager.soundVolume
        mView.switchVibrate.setOnCheckedChangeListener { _, isChecked ->
            FeedBackManager.vibrateEnable = isChecked
        }
        mView.switchVibrate.isChecked = FeedBackManager.vibrateEnable
        mView.btnFeedback.setOnClickListener {
            val feedbackHandler = GameCenter.onFeedbackClick
            if (feedbackHandler != null) {
                feedbackHandler(requireContext())
            } else {
                AppUtil.jumpToMarket(requireContext())
            }
        }
        val privacyPolicyUrl = GameCenter.privacyPolicyUrl
        if (privacyPolicyUrl.isNullOrBlank()) {
            mView.btnPrivacyPolicy.visibility = View.GONE
        } else {
            mView.btnPrivacyPolicy.visibility = View.VISIBLE
            mView.btnPrivacyPolicy.setOnClickListener {
                AppUtil.viewH5(privacyPolicyUrl)
            }
        }
        val termsOfServiceUrl = GameCenter.termsOfServiceUrl
        if (termsOfServiceUrl.isNullOrBlank()) {
            mView.btnTermsService.visibility = View.GONE
        } else {
            mView.btnTermsService.visibility = View.VISIBLE
            mView.btnTermsService.setOnClickListener {
                AppUtil.viewH5(termsOfServiceUrl)
            }
        }
        val contactUsUrl = GameCenter.contactUsUrl
        if (contactUsUrl.isNullOrBlank()) {
            mView.btnContactUs.visibility = View.GONE
        } else {
            mView.btnContactUs.visibility = View.VISIBLE
            mView.btnContactUs.setOnClickListener {
                AppUtil.viewH5(contactUsUrl)
            }
        }

        SettingConfig.datas.forEach { data ->
            val itemView = LayoutSettingItemBinding.inflate(layoutInflater, mView.llSetting, true)
            itemView.tvItem.setText(data.nameResId)
            itemView.btnItem.setOnClickListener {
                AppUtil.viewH5(data.url)
            }
        }
    }
}